import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import type { Video } from '@/types'

export interface PlayerState {
  playing: boolean
  muted: boolean
  volume: number
  currentTime: number
  duration: number
  buffering: boolean
  failed: boolean
  mediaError: number | null
}

const IDLE: PlayerState = {
  playing: false,
  muted: true,
  volume: 0.8,
  currentTime: 0,
  duration: 0,
  buffering: false,
  failed: false,
  mediaError: null,
}

type Slots = Record<number, HTMLVideoElement | null>

/**
 * 三槽 <video> 池（docs/04-stream-engine.md §3）。
 *
 * 硬性约束：
 * 1. 元素只创建一次，切换时只换 src，绝不重建 DOM。
 * 2. 任何时刻只有一个槽在播；playExclusive 是全项目唯一调用 play() 的地方。
 * 3. 释放三步：pause → removeAttribute('src') → load()，否则 Safari 漏内存。
 *
 * 槽的编号与语义无关：index % 3 决定当前是哪个物理槽。
 */
export function useVideoPool() {
  const refs = useRef<Slots>({ 0: null, 1: null, 2: null })
  const [state, setState] = useState<PlayerState>(IDLE)
  const [blocked, setBlocked] = useState(false)

  const register = useCallback((slot: number, el: HTMLVideoElement | null) => {
    refs.current[slot] = el
  }, [])

  const each = useCallback((fn: (el: HTMLVideoElement) => void) => {
    for (const slot of [0, 1, 2]) {
      const el = refs.current[slot]
      if (el) fn(el)
    }
  }, [])

  const playExclusive = useCallback(
    async (activeSlot: number) => {
      for (const slot of [0, 1, 2]) {
        if (slot !== activeSlot) refs.current[slot]?.pause()
      }
      const el = refs.current[activeSlot]
      if (!el) return
      try {
        await el.play()
        setBlocked(false)
      } catch (cause) {
        const name = cause instanceof DOMException ? cause.name : ''
        if (name === 'NotAllowedError') setBlocked(true)
      }
    },
    [],
  )

  const pauseAll = useCallback(() => each((el) => el.pause()), [each])

  const assign = useCallback((slot: number, video: Video | null) => {
    const el = refs.current[slot]
    if (!el) return

    if (!video) {
      if (el.dataset.vid) {
        el.pause()
        el.removeAttribute('src')
        el.load()
        delete el.dataset.vid
      }
      return
    }

    if (el.dataset.vid === String(video.id)) return
    el.dataset.vid = String(video.id)
    el.src = video.streamUrl
    el.load()
  }, [])

  const setMuted = useCallback(
    (next: boolean) => {
      each((el) => {
        el.muted = next
      })
      setState((s) => ({ ...s, muted: next }))
    },
    [each],
  )

  const setVolume = useCallback(
    (next: number) => {
      each((el) => {
        el.volume = next
      })
      setState((s) => ({ ...s, volume: next }))
    },
    [each],
  )

  /**
   * 跳到指定秒数。
   *
   * 显式传 slot 是必要的：拖动进度条时会先暂停，此时没有任何元素是
   * "正在播放"的，靠 !paused 反查会拿到错误的槽。
   *
   * 精度：直接写 currentTime 浮点值，浏览器会 seek 到包含该时间戳的
   * 那一帧（Chrome / Safari 都是 frame-accurate seeking）。
   */
  const seek = useCallback((seconds: number, slot?: number) => {
    const player =
      slot !== undefined
        ? refs.current[slot]
        : ([0, 1, 2].map((s) => refs.current[s]).find((v) => v && !v.paused) ??
          refs.current[0])
    if (!player) return
    const dur = Number.isFinite(player.duration) ? player.duration : 0

    /* 关键：不要精确 seek 到 duration。
       正好落在末尾会立刻触发 ended，进而触发「播完自动下一条」——
       用户只是想看最后一帧，却被切到了下一个视频。
       留半帧的余量。 */
    const guard = dur > 0.3 ? Math.min(0.05, dur * 0.01) : 0
    const max = dur > 0 ? dur - guard : seconds
    const target = Math.max(0, Math.min(seconds, max))
    if (!Number.isFinite(target)) return

    try {
      /* 一次赋值到位。不要"先设 0 再设目标"——两次连续 seek 会互相
         打断，浏览器最终可能两次都丢掉，表现就是 ended 之后彻底拖不动。
         赋非末尾值本身就会清除 ended 状态（已实测）。 */
      player.currentTime = target
    } catch {
      /* 元数据尚未就绪时可能抛错，忽略 */
    }
  }, [])

  const handlers = useMemo(
    () => ({
      onTimeUpdate: (event: React.SyntheticEvent<HTMLVideoElement>) => {
        const el = event.currentTarget
        setState((s) =>
          Math.abs(s.currentTime - el.currentTime) < 0.05
            ? s
            : { ...s, currentTime: el.currentTime },
        )
      },
      onDurationChange: (event: React.SyntheticEvent<HTMLVideoElement>) => {
        const el = event.currentTarget
        if (Number.isFinite(el.duration)) setState((s) => ({ ...s, duration: el.duration }))
      },
      onPlay: () => setState((s) => ({ ...s, playing: true, buffering: false })),
      onPause: () => setState((s) => ({ ...s, playing: false })),
      onWaiting: () => setState((s) => ({ ...s, buffering: true })),
      onPlaying: () => setState((s) => ({ ...s, buffering: false, failed: false })),
      onError: (event: React.SyntheticEvent<HTMLVideoElement>) => {
        const code = event.currentTarget.error?.code ?? null
        setState((s) => ({ ...s, failed: true, mediaError: code, buffering: false }))
      },
      onLoadedMetadata: (event: React.SyntheticEvent<HTMLVideoElement>) => {
        const el = event.currentTarget
        if (Number.isFinite(el.duration)) {
          setState((s) => ({ ...s, duration: el.duration, failed: false }))
        }
      },
    }),
    [],
  )

  const reset = useCallback(
    () => setState((s) => ({ ...IDLE, muted: s.muted, volume: s.volume })),
    [],
  )

  useEffect(() => {
    return () => {
      for (const slot of [0, 1, 2]) {
        const el = refs.current[slot]
        if (!el) continue
        el.pause()
        el.removeAttribute('src')
        el.load()
      }
    }
  }, [])

  return {
    register,
    assign,
    playExclusive,
    pauseAll,
    setMuted,
    setVolume,
    seek,
    reset,
    state,
    blocked,
    setBlocked,
    handlers,
  }
}
