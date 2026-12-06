import { useEffect, useRef, useState } from 'react'
import { cn } from '@/lib/cn'
import { formatPrecise } from '@/lib/format'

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

/**
 * 可拖动进度条（播放器用）。
 *
 * 这里的几个状态是有原因的，改动前请先读：
 *
 * - dragPct    拖动中的本地位置。外部 value 来自 timeupdate（一秒几次），
 *              直接跟随会一顿一顿。
 * - pendingPct 松手后的暂留位置。seek 要等下一帧才生效，如果立刻把视觉
 *              交还给外部值，画面会先弹回原位 —— 就是"拖了又弹回去"。
 * - dragging   自己维护，不用 hasPointerCapture()：后者在指针已释放、
 *              或某些嵌入环境里返回 false，会让 pointermove 被静默跳过。
 */
export function Slider({
  value,
  duration,
  onScrubStart,
  onScrub,
  onScrubEnd,
  className,
  ariaLabel,
}: {
  value: number
  /** 总时长（秒）。给了才显示时间提示。 */
  duration?: number
  onScrubStart?: () => void
  onScrub?: (next: number) => void
  onScrubEnd?: (next: number) => void
  className?: string
  ariaLabel: string
}) {
  const pct = Math.max(0, Math.min(100, value))

  const [dragPct, setDragPct] = useState<number | null>(null)
  const [pendingPct, setPendingPct] = useState<number | null>(null)
  const dragging = useRef(false)
  const wrapRef = useRef<HTMLDivElement | null>(null)

  useEffect(() => {
    if (pendingPct === null) return
    if (Math.abs(pct - pendingPct) < 1.5) setPendingPct(null)
  }, [pct, pendingPct])

  // seek 因故没生效时也要交还控制权，不能一直卡在 pending
  useEffect(() => {
    if (pendingPct === null) return
    const t = window.setTimeout(() => setPendingPct(null), 1200)
    return () => window.clearTimeout(t)
  }, [pendingPct])

  const scrubbing = dragPct !== null
  const shown = dragPct ?? pendingPct ?? pct

  const posOf = (clientX: number, el: HTMLElement) => {
    const rect = el.getBoundingClientRect()
    return Math.max(0, Math.min(100, ((clientX - rect.left) / rect.width) * 100))
  }

  const seconds = duration && duration > 0 ? (shown / 100) * duration : null

  /* 时间气泡贴边时不要溢出容器 */
  const bubbleShift = shown < 6 ? '8%' : shown > 94 ? '-8%' : '0'

  return (
    <div className="slider-wrap" ref={wrapRef}>
      {scrubbing && seconds !== null ? (
        <div
          className="slider-time"
          style={{ left: `${shown}%`, marginLeft: bubbleShift }}
          aria-hidden
        >
          {formatPrecise(seconds)}
        </div>
      ) : null}

      <div
        className={cn('slider group', className)}
        role="slider"
        aria-label={ariaLabel}
        aria-valuenow={Math.round(shown)}
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuetext={seconds !== null ? formatPrecise(seconds) : undefined}
        aria-orientation="horizontal"
        tabIndex={0}
        data-scrubbing={scrubbing || undefined}
        onPointerDown={(e) => {
          // 不让事件冒泡到 window：那里挂着「首次交互解锁播放」的监听，
          // 会在拖动的同一瞬间把视频重新播起来，抵消掉 scrubStart 的暂停。
          e.stopPropagation()
          dragging.current = true
          try {
            e.currentTarget.setPointerCapture(e.pointerId)
          } catch {
            /* 捕获失败不影响拖动，dragging 标记已经置位 */
          }
          const next = posOf(e.clientX, e.currentTarget)
          setPendingPct(null)
          setDragPct(next)
          onScrubStart?.()
          onScrub?.(next)
        }}
        onPointerMove={(e) => {
          if (!dragging.current) return
          const next = posOf(e.clientX, e.currentTarget)
          setDragPct(next)
          onScrub?.(next)
        }}
        onPointerUp={(e) => {
          if (!dragging.current) return
          e.stopPropagation()
          dragging.current = false
          const next = posOf(e.clientX, e.currentTarget)
          try {
            e.currentTarget.releasePointerCapture(e.pointerId)
          } catch {
            /* 已自动释放 */
          }
          setDragPct(null)
          setPendingPct(next)
          onScrubEnd?.(next)
        }}
        onPointerCancel={() => {
          dragging.current = false
          setDragPct(null)
          setPendingPct(null)
        }}
        onLostPointerCapture={() => {
          if (dragging.current) {
            dragging.current = false
            setDragPct(null)
          }
        }}
        /* 拖动进度条时不能让触摸事件冒泡到舞台——否则会被当成上下滑，
           直接切走视频。 */
        onTouchStart={(e) => e.stopPropagation()}
        onTouchMove={(e) => e.stopPropagation()}
        onTouchEnd={(e) => e.stopPropagation()}
      >
        <div className="slider-fill" style={{ width: `${shown}%` }} />
        <div className="slider-knob" style={{ left: `${shown}%` }} />
      </div>
    </div>
  )
}
