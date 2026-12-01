import { cn } from '@/lib/cn'

/** 只读进度条：3px，必须配文字百分比 */
export function Meter({
  value,
  className,
}: {
  value: number
  className?: string
}) {
  const pct = Math.max(0, Math.min(100, value))
  return (
    <div className={cn('meter', className)} role="progressbar" aria-valuenow={Math.round(pct)}>
      <div className="meter-fill" style={{ width: `${pct}%` }} />
    </div>
  )
}

/** 可拖动进度条（播放器用） */
export function Slider({
  value,
  onScrub,
  onScrubEnd,
  className,
  ariaLabel,
}: {
  value: number
  onScrub?: (next: number) => void
  onScrubEnd?: (next: number) => void
  className?: string
  ariaLabel: string
}) {
  const pct = Math.max(0, Math.min(100, value))

  const handle = (clientX: number, el: HTMLElement, commit: boolean) => {
    const rect = el.getBoundingClientRect()
    const next = ((clientX - rect.left) / rect.width) * 100
    const clamped = Math.max(0, Math.min(100, next))
    if (commit) onScrubEnd?.(clamped)
    else onScrub?.(clamped)
  }

  return (
    <div
      className={cn('slider group', className)}
      role="slider"
      aria-label={ariaLabel}
      aria-valuenow={Math.round(pct)}
      aria-valuemin={0}
      aria-valuemax={100}
      tabIndex={0}
      onPointerDown={(e) => {
        e.currentTarget.setPointerCapture(e.pointerId)
        handle(e.clientX, e.currentTarget, false)
      }}
      onPointerMove={(e) => {
        if (e.currentTarget.hasPointerCapture(e.pointerId)) {
          handle(e.clientX, e.currentTarget, false)
        }
      }}
      onPointerUp={(e) => {
        if (e.currentTarget.hasPointerCapture(e.pointerId)) {
          handle(e.clientX, e.currentTarget, true)
          e.currentTarget.releasePointerCapture(e.pointerId)
        }
      }}
    >
      <div className="slider-fill" style={{ width: `${pct}%` }} />
      <div className="slider-knob" style={{ left: `${pct}%` }} />
    </div>
  )
}
