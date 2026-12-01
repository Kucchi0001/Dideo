import { useCallback, useEffect, useRef, useState } from 'react'
import type { Video } from '@/types'
import { getVideo, streamNext, type StreamPool } from '@/lib/api'

export interface TrailEntry {
  seq: number
  video: Video
  reported: boolean
}

const BATCH = 8
const PREFETCH_AHEAD = 3
const EXCLUDE_TAIL = 24

/**
 * Trail 轨迹模型（docs/04-stream-engine.md §1）。
 *
 * index 是唯一真相：上滑只增、下滑只减。走到轨迹末端才拉新的一批，
 * 所以"下滑回到上一条"走的是你自己的浏览轨迹，而不是文件系统顺序。
 *
 * initialVideoId：从仓库页点某个视频进来时，把它放到轨迹起点。
 */
export function useTrailEngine(initialVideoId?: number | null) {
  const [entries, setEntries] = useState<TrailEntry[]>([])
  const [index, setIndex] = useState(0)
  const [pool, setPool] = useState<StreamPool | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<Error | null>(null)
  const [exhausted, setExhausted] = useState(false)

  const seqRef = useRef(0)
  const fetchingRef = useRef(false)
  const entriesRef = useRef<TrailEntry[]>([])
  entriesRef.current = entries

  const loadMore = useCallback(async () => {
    if (fetchingRef.current) return
    fetchingRef.current = true
    try {
      const current = entriesRef.current
      const tail = current.slice(-EXCLUDE_TAIL).map((e) => e.video.id)
      const result = await streamNext(BATCH, tail)
      setPool(result.pool)
      setError(null)

      if (result.items.length === 0) {
        setExhausted(true)
        return
      }

      setEntries((prev) => {
        const known = new Set(prev.map((e) => e.video.id))
        const fresh = result.items
          .filter((v) => !known.has(v.id))
          .map((v) => ({ seq: seqRef.current++, video: v, reported: false }))
        return fresh.length ? [...prev, ...fresh] : prev
      })
    } catch (cause) {
      setError(cause instanceof Error ? cause : new Error('加载失败'))
    } finally {
      fetchingRef.current = false
      setLoading(false)
    }
  }, [])

  /* 首次加载 */
  useEffect(() => {
    void loadMore()
  }, [loadMore])

  const advance = useCallback(() => {
    setIndex((i) => {
      const next = i + 1
      if (next >= entriesRef.current.length) {
        void loadMore()
        return i
      }
      return next
    })
  }, [loadMore])

  const retreat = useCallback(() => {
    setIndex((i) => (i > 0 ? i - 1 : i))
  }, [])

  const jumpTo = useCallback((target: number) => {
    setIndex(() => {
      const clamped = Math.max(0, Math.min(target, entriesRef.current.length - 1))
      return clamped
    })
  }, [])

  /* 预取：当前位置之后不足 PREFETCH_AHEAD 条时补货 */
  useEffect(() => {
    if (exhausted) return
    if (entries.length - index <= PREFETCH_AHEAD) void loadMore()
  }, [entries.length, index, exhausted, loadMore])

  /* 从仓库页点进来：把指定的视频放到轨迹起点，只应用一次 */
  const jumpedRef = useRef(false)
  useEffect(() => {
    if (jumpedRef.current) return
    if (initialVideoId == null) {
      jumpedRef.current = true
      return
    }
    if (entries.length === 0) return
    jumpedRef.current = true

    const position = entries.findIndex((entry) => entry.video.id === initialVideoId)
    if (position >= 0) {
      setIndex(position)
      return
    }

    /* 不在当前批次里：单独取回来插到队首 */
    void getVideo(initialVideoId)
      .then((video) => {
        setEntries((prev) => {
          if (prev.some((e) => e.video.id === video.id)) return prev
          return [{ seq: seqRef.current++, video, reported: false }, ...prev]
        })
        setIndex(0)
      })
      .catch(() => undefined)
  }, [initialVideoId, entries])

  const current = entries[index]?.video ?? null
  const ahead = entries.slice(index + 1, index + 4).map((e) => e.video)
  const behind = index > 0 ? (entries[index - 1]?.video ?? null) : null

  return {
    entries,
    index,
    current,
    ahead,
    behind,
    pool,
    loading,
    error,
    exhausted,
    total: entries.length,
    advance,
    retreat,
    jumpTo,
    reload: loadMore,
  }
}
