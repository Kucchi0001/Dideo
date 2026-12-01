import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import type { CSSProperties } from 'react'
import { ArrowDownWideNarrow, ImageOff, Loader2, RefreshCw, Search, Trash2 } from 'lucide-react'
import type { Video } from '@/types'
import { deleteVideo, listVideos, warmupCovers, type VideoListParams } from '@/lib/api'
import { useLibraryPrefs } from '@/lib/prefsStore'
import { formatBytes, formatDuration } from '@/lib/format'
import { Badge, Chip } from '@/ui/Badge'
import { Button } from '@/ui/Button'
import { Input } from '@/ui/Input'
import { CardSkeletonGrid } from '@/ui/Skeleton'
import { EmptyState, ErrorState } from '@/ui/States'

type Filter = 'all' | 'playable' | 'needsConvert' | 'missing'
type Sort = NonNullable<VideoListParams['sort']>

const FILTERS: Array<{ key: Filter; label: string }> = [
  { key: 'all', label: '全部' },
  { key: 'playable', label: '可播放' },
  { key: 'needsConvert', label: '需转换' },
  { key: 'missing', label: '已丢失' },
]

const SORTS: Array<{ key: Sort; label: string }> = [
  { key: 'indexedAt', label: '索引时间' },
  { key: 'duration', label: '时长' },
  { key: 'size', label: '大小' },
  { key: 'title', label: '标题' },
]

const PAGE = 60

function cardBadge(video: Video) {
  if (video.status === 'missing') return <Badge tone="danger">丢失</Badge>
  if (video.mediaState === 'failed') return <Badge tone="danger">失败</Badge>
  if (video.mediaState !== 'ready') return <Badge tone="neutral">处理中</Badge>
  if (video.playable === 'no_browser') return <Badge tone="warn">需转换</Badge>
  return null
}

function VideoCard({
  video,
  showFilename,
  originalRatio,
  onOpen,
  onRemove,
  removing,
}: {
  video: Video
  showFilename: boolean
  originalRatio: boolean
  onOpen: (v: Video) => void
  onRemove: (v: Video) => void
  removing: boolean
}) {
  const [confirming, setConfirming] = useState(false)
  const confirmTimer = useRef<number | null>(null)

  useEffect(() => {
    return () => {
      if (confirmTimer.current) window.clearTimeout(confirmTimer.current)
    }
  }, [])

  const handleRemove = (event: React.MouseEvent) => {
    event.stopPropagation()
    if (!confirming) {
      setConfirming(true)
      confirmTimer.current = window.setTimeout(() => setConfirming(false), 4000)
      return
    }
    if (confirmTimer.current) window.clearTimeout(confirmTimer.current)
    setConfirming(false)
    onRemove(video)
  }

  const style = {
    '--cover': video.coverUrl ? `url("${video.coverUrl}")` : 'none',
    '--video-ratio': String(video.aspectRatio ?? 0.75),
  } as CSSProperties
  const badge = cardBadge(video)

  return (
    <article className="flex flex-col">
      <button
        type="button"
        className="video-card w-full text-left"
        style={style}
        data-ratio={originalRatio ? 'original' : undefined}
        aria-label={'播放 ' + video.title}
        onClick={() => onOpen(video)}
      >
        {video.coverUrl ? (
          <img
            className="video-card-media"
            src={video.coverUrl}
            alt=""
            loading="lazy"
            decoding="async"
            draggable={false}
          />
        ) : (
          <span className="card-placeholder">
            <span className="card-placeholder-inner">
              {video.mediaState === 'ready' ? (
                <ImageOff size={18} strokeWidth={1.5} />
              ) : (
                <RefreshCw size={16} strokeWidth={1.6} className="animate-spin" />
              )}
              {video.mediaState === 'ready' ? '无封面' : '生成中'}
            </span>
          </span>
        )}
        <span className="video-card-duration">{formatDuration(video.duration)}</span>
        {badge ? <span className="video-card-badge">{badge}</span> : null}

        <span
          role="button"
          tabIndex={0}
          className="video-card-remove"
          data-confirming={confirming || undefined}
          aria-label={confirming ? '确认从库中移除' : '从库中移除'}
          title={confirming ? '再点一次确认移除（不会删原始文件）' : '从库中移除'}
          onClick={handleRemove}
          onKeyDown={(e) => {
            if (e.key === 'Enter' || e.key === ' ') {
              e.preventDefault()
              handleRemove(e as unknown as React.MouseEvent)
            }
          }}
        >
          {removing ? (
            <Loader2 size={12} className="animate-spin" strokeWidth={2.4} />
          ) : confirming ? (
            <span className="text-[10px] font-medium">确认?</span>
          ) : (
            <Trash2 size={12} strokeWidth={2.1} />
          )}
        </span>
      </button>

      <div className="video-card-body">
        <h3 className="video-card-title">{video.title}</h3>
        {showFilename ? (
          <p className="video-card-meta">
            {video.filename} · {formatBytes(video.sizeBytes)}
          </p>
        ) : null}
      </div>
    </article>
  )
}

export function LibraryPage() {
  const navigate = useNavigate()
  const library = useLibraryPrefs()
  const [query, setQuery] = useState('')
  const [debounced, setDebounced] = useState('')
  const [filter, setFilter] = useState<Filter>('all')
  const [sort, setSort] = useState<Sort>('indexedAt')
  const sortApplied = useRef(false)

  /* 默认排序来自设置，只在首次加载时套用一次，不覆盖用户手动切换 */
  useEffect(() => {
    if (sortApplied.current) return
    if (!library.defaultSort) return
    sortApplied.current = true
    setSort((library.defaultSort as Sort) ?? 'indexedAt')
  }, [library.defaultSort])

  const [items, setItems] = useState<Video[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(true)
  const [loadingMore, setLoadingMore] = useState(false)
  const [error, setError] = useState<Error | null>(null)

  const requestId = useRef(0)
  const warmed = useRef<Set<number>>(new Set())
  const [removingId, setRemovingId] = useState<number | null>(null)

  /* 搜索防抖 */
  useEffect(() => {
    const t = window.setTimeout(() => setDebounced(query.trim()), 260)
    return () => window.clearTimeout(t)
  }, [query])

  const params = useMemo(() => {
    const base: VideoListParams = {
      q: debounced || undefined,
      sort,
      order: sort === 'title' ? 'asc' : 'desc',
      limit: PAGE,
      offset: 0,
    }
    if (filter === 'playable') {
      base.status = 'ok'
      base.playable = true
    } else if (filter === 'missing') {
      base.status = 'missing'
    } else if (filter === 'needsConvert') {
      // 后端没有 playable=no_browser 的筛选位，拉回 ok 集合后在前端过滤
      base.status = 'ok'
    } else {
      base.status = 'all'
    }
    return base
  }, [debounced, sort, filter])

  const fetchFirst = useCallback(async () => {
    const token = ++requestId.current
    setLoading(true)
    setError(null)
    try {
      const result = await listVideos(params)
      if (token !== requestId.current) return
      const filtered =
        filter === 'needsConvert'
          ? result.items.filter((v) => v.playable === 'no_browser')
          : result.items
      setItems(filtered)
      setTotal(result.total)
    } catch (cause) {
      if (token !== requestId.current) return
      setError(cause instanceof Error ? cause : new Error('加载失败'))
    } finally {
      if (token === requestId.current) setLoading(false)
    }
  }, [params, filter])

  useEffect(() => {
    void fetchFirst()
  }, [fetchFirst])

  /* 视口内封面优先：把还没 ready 的 id 提到队列前面 */
  useEffect(() => {
    const pending = items
      .filter((v) => v.mediaState !== 'ready' && !warmed.current.has(v.id))
      .slice(0, 40)
      .map((v) => v.id)
    if (pending.length === 0) return
    const t = window.setTimeout(() => {
      pending.forEach((id) => warmed.current.add(id))
      void warmupCovers(pending).catch(() => undefined)
    }, 500)
    return () => window.clearTimeout(t)
  }, [items])

  const loadMore = useCallback(async () => {
    if (loadingMore || items.length >= total) return
    setLoadingMore(true)
    try {
      const result = await listVideos({ ...params, offset: items.length })
      setItems((prev) => {
        const seen = new Set(prev.map((v) => v.id))
        return [...prev, ...result.items.filter((v) => !seen.has(v.id))]
      })
    } catch {
      /* 加载更多失败不打断已有内容 */
    } finally {
      setLoadingMore(false)
    }
  }, [items.length, total, params, loadingMore])

  const handleRemove = useCallback(
    async (video: Video) => {
      setRemovingId(video.id)
      try {
        await deleteVideo(video.id, 'record')
        setItems((prev) => prev.filter((v) => v.id !== video.id))
        setTotal((t) => Math.max(0, t - 1))
      } catch (cause) {
        setError(cause instanceof Error ? cause : new Error('移除失败'))
      } finally {
        setRemovingId(null)
      }
    },
    [],
  )

  const sortedLabel = SORTS.find((s) => s.key === sort)?.label ?? '排序'

  return (
    <div className="flex flex-col" style={{ paddingBottom: 'calc(var(--tab-h) + var(--safe-bottom) + 28px)' }}>
      <div className="page-head">
        <div className="page-head-title">
          <h1 className="page-title">视频仓库</h1>
          <span className="page-count">
            {items.length} / {total}
          </span>
        </div>
        <div className="flex-1" />
        <div className="w-full sm:w-[240px]">
          <Input
            icon={<Search size={15} strokeWidth={1.9} />}
            placeholder="搜索标题或文件名"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            aria-label="搜索视频"
          />
        </div>
        <button
          type="button"
          className="btn btn-ghost btn-sm shrink-0 gap-1.5"
          onClick={() => {
            const order = SORTS.map((s) => s.key)
            const next = order[(order.indexOf(sort) + 1) % order.length]
            setSort(next ?? 'indexedAt')
          }}
          title="切换排序"
        >
          <ArrowDownWideNarrow size={14} strokeWidth={2} />
          {sortedLabel}
        </button>
      </div>

      <div className="filter-row">
        {FILTERS.map((f) => (
          <Chip key={f.key} active={filter === f.key} onClick={() => setFilter(f.key)}>
            {f.label}
          </Chip>
        ))}
      </div>

      {error ? (
        <ErrorState
          title="无法加载视频列表"
          description={error.message}
          action={
            <Button variant="secondary" size="sm" onClick={() => void fetchFirst()}>
              重试
            </Button>
          }
        />
      ) : loading ? (
        <CardSkeletonGrid count={12} />
      ) : items.length === 0 ? (
        <EmptyState
          title={debounced ? '没有匹配的视频' : '这个库还是空的'}
          description={
            debounced
              ? '换个关键词，或者把筛选切回「全部」。'
              : '把视频放进挂载目录，然后在设置里点一次扫描。'
          }
        />
      ) : (
        <>
          <div className={library.cardRatio === 'original' ? 'video-masonry' : 'video-grid'}>
            {items.map((video) => (
              <VideoCard
                key={video.id}
                video={video}
                showFilename={library.showFilename}
                originalRatio={library.cardRatio === 'original'}
                onOpen={(v) => navigate('/?v=' + v.id)}
                onRemove={(v) => void handleRemove(v)}
                removing={removingId === video.id}
              />
            ))}
          </div>

          {items.length < total ? (
            <div className="mt-8 flex justify-center">
              <Button
                variant="secondary"
                size="sm"
                onClick={() => void loadMore()}
                disabled={loadingMore}
                icon={
                  loadingMore ? (
                    <Loader2 size={14} className="animate-spin" strokeWidth={2} />
                  ) : undefined
                }
              >
                {loadingMore ? '加载中…' : `加载更多（还有 ${total - items.length} 条）`}
              </Button>
            </div>
          ) : null}
        </>
      )}
    </div>
  )
}
