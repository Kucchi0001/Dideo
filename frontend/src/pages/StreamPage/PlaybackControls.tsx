import { ChevronDown, ChevronUp, Pause, Play, Volume2, VolumeX } from 'lucide-react'
import { IconButton } from '@/ui/Button'
import { Slider } from '@/ui/Meter'
import { formatDuration } from '@/lib/format'
import { cn } from '@/lib/cn'

export interface PlaybackControlsProps {
  playing: boolean
  progress: number
  elapsed: number
  duration: number | null
  muted: boolean
  onTogglePlay: () => void
  onToggleMute: () => void
  onSeek: (pct: number) => void
  onScrubStart?: () => void
  onScrub?: (pct: number) => void
  onPrev: () => void
  onNext: () => void
  canPrev: boolean
  canNext: boolean
  /** T0：与信息区合并成一块紧凑底栏 */
  inline?: boolean
}

export function PlaybackControls({
  playing,
  progress,
  elapsed,
  duration,
  muted,
  onTogglePlay,
  onToggleMute,
  onSeek,
  onScrubStart,
  onScrub,
  onPrev,
  onNext,
  canPrev,
  canNext,
  inline = false,
}: PlaybackControlsProps) {
  return (
    <div className={cn('flex flex-col', inline ? 'gap-2.5' : 'gap-2')}>
      <Slider
        value={progress}
        duration={duration ?? undefined}
        onScrubStart={onScrubStart}
        onScrub={onScrub}
        onScrubEnd={onSeek}
        ariaLabel="播放进度"
        className="group/slider"
      />

      <div className="stage-controls flex items-center gap-1">
        <IconButton
          label={playing ? '暂停' : '播放'}
          large={inline}
          onClick={onTogglePlay}
          className={inline ? '' : 'text-fg'}
        >
          {playing ? (
            <Pause size={inline ? 22 : 18} strokeWidth={1.75} fill="currentColor" />
          ) : (
            <Play size={inline ? 22 : 18} strokeWidth={1.75} fill="currentColor" />
          )}
        </IconButton>

        <span className="num ml-1 text-[11.5px] text-fg-dim">
          {formatDuration(elapsed)}
          <span className="text-fg-off"> / </span>
          {formatDuration(duration)}
        </span>

        <div className="flex-1" />

        <IconButton label={muted ? '取消静音' : '静音'} onClick={onToggleMute}>
          {muted ? <VolumeX size={18} strokeWidth={1.75} /> : <Volume2 size={18} strokeWidth={1.75} />}
        </IconButton>

        {inline ? null : (
          <>
            <span className="mx-1 h-4 w-px bg-[var(--color-line-soft)]" aria-hidden />
            <IconButton label="上一条" onClick={onPrev} disabled={!canPrev}>
              <ChevronUp size={18} strokeWidth={1.75} />
            </IconButton>
            <IconButton label="下一条" onClick={onNext} disabled={!canNext}>
              <ChevronDown size={18} strokeWidth={1.75} />
            </IconButton>
          </>
        )}
      </div>
    </div>
  )
}
