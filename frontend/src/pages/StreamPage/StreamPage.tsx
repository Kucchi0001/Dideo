import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { AlertTriangle, FileWarning, Loader2, Play, VolumeX } from 'lucide-react'
import type { CSSProperties } from 'react'
import { Backdrop } from '@/ui/Backdrop'
import { Button } from '@/ui/Button'
import { useBackdropStore } from '@/lib/backdropStore'
import { useLayoutTier } from '@/lib/useLayoutTier'
import { useSearchParams } from 'react-router-dom'
import { postHistory, sendHistoryBeacon } from '@/lib/api'
import { usePlaybackPrefs, usePrefs } from '@/lib/prefsStore'
import { BrandMark } from '@/app/shell/Nav'
import { PlaybackControls } from './PlaybackControls'
import { StageOverlay } from './StageOverlay'
import { VideoStage, entryIndexForSlot, slotForEntry } from './VideoStage'
import { useTrailEngine } from './useTrailEngine'
import { useVideoPool } from './useVideoPool'

const WHEEL_THRESHOLD = 60
const WHEEL_COOLDOWN = 420
const HISTORY_MIN_SECONDS = 3

export function StreamPage() {
  const tier = useLayoutTier()
  const [searchParams] = useSearchParams()
  const initialVideoId = useMemo(() => {
    const raw = searchParams.get('v')
    const parsed = raw ? Number.parseInt(raw, 10) : Number.NaN
    return Number.isFinite(parsed) ? parsed : null
  }, [searchParams])
  const trail = useTrailEngine(initialVideoId)
  const pool = useVideoPool()
  const setBackdrop = useBackdropStore((s) => s.setSrc)

  const { assign, playExclusive, pauseAll, reset, setMuted, seek, handlers, state, blocked } = pool
  const playback = usePlaybackPrefs()
  const prefsReady = usePrefs((s) => s.ready)
  const [unlockHint, setUnlockHint] = useState(false)
  const reportedRef = useRef<Set<number>>(new Set())

  const current = trail.current
  const activeSlot = slotForEntry(trail.index)

  /* ── UI 自动隐藏 ────────────────────────────────────────────
     默认不显示：播放中只留画面，进度条与信息全部隐藏。
     暂停 → 恒定显示；播放中 → 交互后短暂显示再隐去。
     触摸/滑动切条时立即隐藏，不留残影。 */
  const [uiVisible, setUiVisible] = useState(false)
  // 区分「用户按了暂停」和「切换到新视频时那一瞬间的 loading」。
  // 后者也会让 state.playing 变 false，但绝不该弹出 UI。
  const [userPaused, setUserPaused] = useState(false)
  const uiTimer = useRef<number | null>(null)

  const clearUiTimer = useCallback(() => {
    if (uiTimer.current !== null) {
      window.clearTimeout(uiTimer.current)
      uiTimer.current = null
    }
  }, [])

  const showUi = useCallback(
    (holdMs = 0) => {
      setUiVisible(true)
      clearUiTimer()
      if (holdMs > 0) {
        uiTimer.current = window.setTimeout(() => setUiVisible(false), holdMs)
      }
    },
    [clearUiTimer],
  )

  const hideUi = useCallback(() => {
    clearUiTimer()
    setUiVisible(false)
  }, [clearUiTimer])

  // 只看用户意图：主动暂停 → 常驻显示；主动恢复 → 2 秒后隐去。
  // 不用 state.playing 直接驱动，否则换条时的加载瞬间会被误判成暂停。
  useEffect(() => {
    clearUiTimer()
    if (userPaused) {
      setUiVisible(true)
    } else {
      uiTimer.current = window.setTimeout(() => setUiVisible(false), 2000)
    }
    return clearUiTimer
  }, [userPaused, clearUiTimer])

  useEffect(() => clearUiTimer, [clearUiTimer])


  /* 全视口背景（仅 T3+ 渲染） */
  useEffect(() => {
    setBackdrop(current?.coverUrl ?? null)
  }, [current?.coverUrl, setBackdrop])

  useEffect(() => () => setBackdrop(null), [setBackdrop])

  /* 槽位分配：只有"新的 ahead"会换 src */
  useEffect(() => {
    for (const slot of [0, 1, 2]) {
      const entryIndex = entryIndexForSlot(slot, trail.index)
      const entry = entryIndex === null ? undefined : trail.entries[entryIndex]
      assign(slot, entry?.video ?? null)
    }
  }, [trail.index, trail.entries, assign])

  /* 切换后：重置读数并让当前槽独占播放 */
  useEffect(() => {
    if (!current) return
    reset()
    void playExclusive(activeSlot)
  }, [current?.id, activeSlot, playExclusive, reset])

  /* 播放 / 暂停 */
  useEffect(() => {
    if (!current) return
    if (state.playing) void playExclusive(activeSlot)
    else pauseAll()
    // 只在 index 或用户意图变化时执行，避免与 timeupdate 互相触发
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [trail.index])

  /* 设置到达后应用一次：默认静音、是否自动播放 */
  const prefsApplied = useRef(false)
  useEffect(() => {
    if (prefsApplied.current || !prefsReady) return
    prefsApplied.current = true
    if (playback.mutedByDefault) setMuted(true)
    else setMuted(false)
    if (!playback.autoplay) pauseAll()
  }, [prefsReady, playback.mutedByDefault, playback.autoplay, setMuted, pauseAll])

  /* 音量也来自设置 */
  useEffect(() => {
    pool.setVolume(playback.volume)
  }, [playback.volume]) // eslint-disable-line react-hooks/exhaustive-deps

  /* 首次交互后重试播放。
     这里**不**动 muted —— 浏览器只禁止「有声自动播放」，静音播放本来就
     允许；用户点了任何东西之后重新 play() 也不会被拦截。
     原来这里无条件 setMuted(false)，于是点一下「暂停」就把设置里的
     默认静音一并解除了。 */
  useEffect(() => {
    const unlock = () => {
      setUnlockHint(false)
      void playExclusive(slotForEntry(trail.index))
    }
    window.addEventListener('pointerdown', unlock, { once: true })
    window.addEventListener('keydown', unlock, { once: true })
    return () => {
      window.removeEventListener('pointerdown', unlock)
      window.removeEventListener('keydown', unlock)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  useEffect(() => {
    setUnlockHint(blocked)
  }, [blocked])

  /* 历史上报：停留满 3 秒且还没报过 */
  useEffect(() => {
    if (!current) return
    if (reportedRef.current.has(current.id)) return
    const id = current.id
    const timer = window.setTimeout(() => {
      reportedRef.current.add(id)
      void postHistory(id, HISTORY_MIN_SECONDS, HISTORY_MIN_SECONDS).catch(() => undefined)
    }, HISTORY_MIN_SECONDS * 1000)
    return () => window.clearTimeout(timer)
  }, [current?.id])

  /* 离开页面时兜底上报最后一条 */
  useEffect(() => {
    const onLeave = () => {
      if (current && !reportedRef.current.has(current.id)) {
        sendHistoryBeacon(current.id, state.currentTime, state.currentTime)
      }
    }
    window.addEventListener('pagehide', onLeave)
    return () => window.removeEventListener('pagehide', onLeave)
  }, [current, state.currentTime])

  /* 键盘 */
  useEffect(() => {
    if (!playback.keyboardEnabled) return
    const onKey = (event: KeyboardEvent) => {
      const target = event.target as HTMLElement | null
      if (target?.closest('input, textarea, [contenteditable="true"]')) return

      if (event.key === 'ArrowDown' || event.key === 'j') {
        event.preventDefault()
        trail.advance()
      } else if (event.key === 'ArrowUp' || event.key === 'k') {
        event.preventDefault()
        trail.retreat()
      } else if (event.key === ' ') {
        event.preventDefault()
        if (state.playing) pauseAll()
        else void playExclusive(activeSlot)
      } else if (event.key === 'm') {
        event.preventDefault()
        setMuted(!state.muted)
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [trail, state.playing, state.muted, activeSlot, pauseAll, playExclusive, setMuted, playback.keyboardEnabled])

  /* 桌面：鼠标在画面上移动时临时显示 UI。
     触控设备没有 hover，靠单点触发，不走这条。 */
  useEffect(() => {
    if (!window.matchMedia('(hover: hover)').matches) return
    const stage = document.querySelector('.stage')
    if (!stage) return
    let last = 0
    const onMove = () => {
      const now = Date.now()
      if (now - last < 400) return
      last = now
      showUi(3000)
    }
    stage.addEventListener('mousemove', onMove, { passive: true })
    return () => stage.removeEventListener('mousemove', onMove)
  }, [showUi])

  /* 滚轮：累计阈值 + 冷却，防触控板惯性一次切多条 */
  const wheel = useRef({ acc: 0, until: 0 })
  useEffect(() => {
    if (!playback.wheelEnabled) return
    const onWheel = (event: WheelEvent) => {
      const target = event.target as HTMLElement | null
      if (target?.closest('[data-scrollable]')) return
      if (Math.abs(event.deltaY) < 12) return
      if (Date.now() < wheel.current.until) return

      wheel.current.acc += event.deltaY
      if (Math.abs(wheel.current.acc) < WHEEL_THRESHOLD) return

      if (wheel.current.acc > 0) trail.advance()
      else trail.retreat()

      wheel.current.acc = 0
      wheel.current.until = Date.now() + WHEEL_COOLDOWN
    }
    window.addEventListener('wheel', onWheel, { passive: true })
    return () => window.removeEventListener('wheel', onWheel)
  }, [trail, playback.wheelEnabled])

  /* 触摸只负责滑动；轻点单击统一走 onClick，否则移动端会双触发 */
  const touch = useRef({ y: 0, t: 0 })
  const gestureConsumed = useRef(false)

  const onTouchStart = useCallback((event: React.TouchEvent) => {
    const t = event.touches[0]
    if (!t) return
    touch.current = { y: t.clientY, t: Date.now() }
    gestureConsumed.current = false
  }, [])

  const onTouchEnd = useCallback(
    (event: React.TouchEvent) => {
      const t = event.changedTouches[0]
      if (!t) return
      const dy = t.clientY - touch.current.y
      const dt = Date.now() - touch.current.t
      const velocity = Math.abs(dy) / Math.max(1, dt)
      const threshold = Math.max(48, Math.min(120, window.innerHeight * 0.12))

      if (Math.abs(dy) > threshold || velocity > 0.45) {
        gestureConsumed.current = true
        hideUi()
        if (dy < 0) trail.advance()
        else trail.retreat()
      }
    },
    [trail, hideUi],
  )

  /* 单击播放/暂停：桌面与移动端同一条路径 */
  const onStageClick = useCallback(
    (event: React.MouseEvent) => {
      const target = event.target as HTMLElement | null
      /* 点在控制条 / 信息叠层上时不切换播放 */
      if (target?.closest('.stage-overlay')) return
      if (gestureConsumed.current) {
        gestureConsumed.current = false
        return
      }
      if (state.playing) {
        pauseAll()
        setUserPaused(true)
      } else {
        void playExclusive(activeSlot)
        setUserPaused(false)
      }
    },
    [state.playing, pauseAll, playExclusive, activeSlot],
  )

  /* 播完是否自动下一条，由设置决定 */
  const handleEnded = useCallback(() => {
    if (playback.advanceOnEnd) trail.advance()
    else pauseAll()
  }, [playback.advanceOnEnd, trail.advance, pauseAll])

  const duration = state.duration || current?.duration || 0
  const progress = duration > 0 ? Math.min(100, (state.currentTime / duration) * 100) : 0

  /* ── 拖动进度条 ────────────────────────────────────────────────
     开始拖动先暂停：暂停状态下 seek 不必等待解码器重新排队，画面能立刻
     跟到手指位置。松手时按拖动前的播放状态决定是否续播。
     中间过程用 rAF 节流，避免一次拖动打出上百次 seek。 */
  const scrubWasPlaying = useRef(false)
  const scrubRaf = useRef<number | null>(null)
  // 拖动期间忽略 ended：seek 到接近末尾时浏览器仍可能抛一次，
  // 那不该被当成"这条播完了"而去切下一条。
  const scrubbingRef = useRef(false)
  const [isScrubbing, setIsScrubbing] = useState(false)

  const scrubStart = useCallback(() => {
    scrubbingRef.current = true
    setIsScrubbing(true)
    scrubWasPlaying.current = state.playing
    pauseAll()
  }, [state.playing, pauseAll])

  const scrubTo = useCallback(
    (pct: number) => {
      if (scrubRaf.current !== null) cancelAnimationFrame(scrubRaf.current)
      scrubRaf.current = requestAnimationFrame(() => {
        scrubRaf.current = null
        if (duration > 0) seek((pct / 100) * duration, activeSlot)
      })
    },
    [duration, seek, activeSlot],
  )

  const scrubEnd = useCallback(
    (pct: number) => {
      if (scrubRaf.current !== null) {
        cancelAnimationFrame(scrubRaf.current)
        scrubRaf.current = null
      }
      if (duration > 0) seek((pct / 100) * duration, activeSlot)
      // 松手后要等 seek 落定再决定是否续播，否则 play() 可能被 seek 打断，
      // 表现就是"松手了但不播"。
      const resume = scrubWasPlaying.current
      window.setTimeout(() => {
        scrubbingRef.current = false
        setIsScrubbing(false)
        if (resume) void playExclusive(activeSlot)
      }, 60)
    },
    [duration, seek, activeSlot, playExclusive],
  )

  useEffect(() => {
    return () => {
      if (scrubRaf.current !== null) cancelAnimationFrame(scrubRaf.current)
    }
  }, [])

  const controlsProps = {
    playing: state.playing,
    progress,
    elapsed: state.currentTime,
    duration: duration || null,
    muted: state.muted,
    onTogglePlay: () => {
      if (state.playing) pauseAll()
      else void playExclusive(activeSlot)
    },
    onToggleMute: () => setMuted(!state.muted),
    onScrubStart: scrubStart,
    onScrub: scrubTo,
    onSeek: scrubEnd,
    onPrev: trail.retreat,
    onNext: trail.advance,
    canPrev: trail.index > 0,
    canNext: !trail.exhausted,
    inline: tier === 0,
  }

  const stageStyle = {
    '--cover': current?.coverUrl ? `url("${current.coverUrl}")` : 'none',
  } as CSSProperties

  /* ── 空态 / 错误态 ─────────────────────────────────────── */
  if (!current) {
    return (
      <div className="stream">
        <div className="stream-main">
          <div className="stage" style={stageStyle}>
            <div className="absolute inset-0 z-[1] grid place-items-center px-6">
              {trail.loading ? (
                <div className="flex flex-col items-center gap-3 text-fg-mute">
                  <Loader2 size={22} className="animate-spin" strokeWidth={1.75} />
                  <span className="text-[13px]">正在加载视频…</span>
                </div>
              ) : (
                <div className="flex max-w-[340px] flex-col items-center gap-3 text-center">
                  <span className="grid h-12 w-12 place-items-center rounded-full bg-[var(--color-danger-soft,rgb(226_88_91_/_0.12))] text-[var(--color-danger)]">
                    <AlertTriangle size={22} strokeWidth={1.75} />
                  </span>
                  <p className="text-[15px] font-medium text-fg">
                    {trail.error ? '无法连接后端' : '还没有可播放的视频'}
                  </p>
                  <p className="text-[12px] leading-[1.6] text-fg-mute">
                    {trail.error
                      ? trail.error.message
                      : '把视频放进挂载目录，扫描完成后就能开始浏览。'}
                  </p>
                  <Button variant="secondary" size="sm" onClick={() => void trail.reload()}>
                    重新加载
                  </Button>
                </div>
              )}
            </div>
          </div>
        </div>
      </div>
    )
  }

  const poolWarning = trail.pool?.degraded !== 'none' && trail.pool !== null

  return (
    <div className="stream">
      <div className="stream-main">
        <div
          className="stage"
          style={stageStyle}
          onTouchStart={onTouchStart}
          onTouchEnd={onTouchEnd}
          onClick={onStageClick}
        >
          <Backdrop src={current.coverUrl} variant="stage" />

          <VideoStage
            index={trail.index}
            register={pool.register}
            handlers={handlers}
            muted={state.muted}
            volume={state.volume}
            preloadCount={playback.preloadCount}
            onEnded={handleEnded}
          />

          {/* 单条加载/解码失败：不阻塞滑动 */}
          {state.failed || current.status === 'missing' ? (
            <div className="absolute inset-0 z-[3] grid place-items-center px-6">
              <div className="flex max-w-[320px] flex-col items-center gap-3 text-center">
                <span className="grid h-12 w-12 place-items-center rounded-full bg-[rgb(226_88_91_/_0.12)] text-[var(--color-danger)]">
                  {current.status === 'missing' ? (
                    <FileWarning size={22} strokeWidth={1.75} />
                  ) : (
                    <AlertTriangle size={22} strokeWidth={1.75} />
                  )}
                </span>
                <p className="text-[15px] font-medium text-fg">
                  {current.status === 'missing'
                    ? '文件已不在磁盘上'
                    : current.playable === 'no_browser'
                      ? '此编码浏览器无法直接播放'
                      : '播放中断'}
                </p>
                <p className="text-[12px] leading-[1.6] text-fg-mute">
                  {current.playable === 'no_browser'
                    ? `${current.container?.toUpperCase() ?? ''} / ${(current.vcodec ?? '').toUpperCase()}`
                    : '可以继续滑到下一条。'}
                </p>
                <Button variant="secondary" size="sm" onClick={trail.advance}>
                  继续下一条
                </Button>
              </div>
            </div>
          ) : null}

          {/* 缓冲指示 */}
          {state.buffering && !state.failed ? (
            <div className="pointer-events-none absolute inset-0 z-[3] grid place-items-center">
              <Loader2 size={26} className="animate-spin text-fg-dim" strokeWidth={1.6} />
            </div>
          ) : null}

          {/* 暂停指示：舞台中央的半透明播放标记。
              拖动进度条时视频也是暂停的，但那是拖动的中间态，
              用 isScrubbing 排除，否则整个拖动过程它都在闪。 */}
          <div
            className="stage-paused"
            data-visible={
              !state.playing &&
              !state.buffering &&
              !state.failed &&
              !isScrubbing &&
              current.status === 'ok'
                ? 'true'
                : undefined
            }
            aria-hidden
          >
            <span className="stage-paused-mark">
              <Play size={26} strokeWidth={1.4} fill="currentColor" />
            </span>
          </div>

          {/* 音频解锁提示 */}
          {unlockHint && state.muted ? (
            <button
              type="button"
              className="absolute left-1/2 top-6 z-[4] flex -translate-x-1/2 items-center gap-2 rounded-full border border-[color:var(--color-line)] bg-[rgb(8_8_10_/_0.7)] px-3 py-1.5 text-[12px] text-fg-dim backdrop-blur-md"
              onClick={() => {
                setMuted(false)
                void playExclusive(activeSlot)
              }}
            >
              <VolumeX size={14} strokeWidth={1.9} />
              点击开启声音
            </button>
          ) : null}

          {poolWarning ? (
            <div className="pointer-events-none absolute left-1/2 top-6 z-[4] -translate-x-1/2 rounded-full border border-[color:var(--color-line)] bg-[rgb(8_8_10_/_0.66)] px-3 py-1 text-[11px] text-fg-mute backdrop-blur-md">
              视频库较小，会较快出现重复
            </div>
          ) : null}

          {tier === 0 ? (
            <div
              className="pointer-events-none absolute left-4 top-0 z-10"
              style={{ paddingTop: 'calc(var(--safe-top) + 12px)' }}
            >
              <BrandMark size={20} />
            </div>
          ) : null}

          <StageOverlay
            video={current}
            index={trail.index}
            total={Math.max(trail.total, trail.index + 1)}
            visible={uiVisible}
            controls={<PlaybackControls {...controlsProps} />}
          />
        </div>
      </div>
    </div>
  )
}