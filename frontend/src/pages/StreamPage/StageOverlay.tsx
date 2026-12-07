import type { ReactNode } from 'react'
import { AlertTriangle, FileWarning } from 'lucide-react'
import type { Video } from '@/types'
import { Badge } from '@/ui/Badge'
import { formatBytes, formatDuration, formatRatio } from '@/lib/format'

function stateBadge(video: Video) {
  if (video.status === 'missing') {
    return (
      <Badge tone="danger" icon={<FileWarning size={11} strokeWidth={2} />}>
        文件丢失
      </Badge>
    )
  }
  if (video.mediaState === 'failed') {
    return (
      <Badge tone="danger" icon={<AlertTriangle size={11} strokeWidth={2} />}>
        解析失败
      </Badge>
    )
  }
  if (video.mediaState === 'pending' || video.mediaState === 'probed') {
    return <Badge tone="neutral">处理中</Badge>
  }
  if (video.playable === 'no_browser') return <Badge tone="warn">需转换</Badge>
  if (video.playable === 'transcoded') return <Badge tone="ok">已转换</Badge>
  return null
}

/**
 * 舞台底部叠层：序号、标题、一行元数据、播放控制。
 * 播放页不放侧栏 —— 舞台独占，信息只留最少的一行。
 */
export function StageOverlay({
  video,
  index,
  total,
  visible,
  controls,
}: {
  video: Video
  index: number
  total: number
  /** 播放中默认隐藏；暂停、或交互后短暂显示时为 true */
  visible: boolean
  controls: ReactNode
}) {
  return (
    <div className="stage-overlay" data-visible={visible ? 'true' : 'false'}>
      <div className="stage-overlay-head">
        <div className="flex items-center gap-2">
          <span className="stage-overlay-index">
            {String(index + 1).padStart(2, '0')}
            <span className="text-fg-off"> / {total}</span>
          </span>
          {stateBadge(video)}
        </div>

        <h1 className="stage-overlay-title">{video.title}</h1>

        <p className="stage-overlay-meta">
          {formatDuration(video.duration)}
          <span className="text-fg-off"> · </span>
          {formatRatio(video.aspectRatio)}
          <span className="text-fg-off"> · </span>
          {formatBytes(video.sizeBytes)}
          <span className="text-fg-off"> · </span>
          {video.ext.toUpperCase()}
        </p>
      </div>

      {controls}
    </div>
  )
}
