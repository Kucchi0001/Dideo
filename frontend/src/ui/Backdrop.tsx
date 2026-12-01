import { useEffect, useRef, useState } from 'react'
import { cn } from '@/lib/cn'

interface Layer {
  key: number
  src: string
}

/**
 * 视频帧模糊背景。两层交叉淡入（docs/06-layout.md §4）。
 * variant=stage 只填舞台内部空白；variant=global 铺满整个视口（仅 T3+）。
 */
export function Backdrop({
  src,
  variant,
  className,
}: {
  src: string | null
  variant: 'stage' | 'global'
  className?: string
}) {
  const [layers, setLayers] = useState<Layer[]>(() =>
    src ? [{ key: 0, src }] : [],
  )
  const seq = useRef(1)
  const lastSrc = useRef(src)

  useEffect(() => {
    if (src === lastSrc.current) return
    lastSrc.current = src

    if (!src) {
      setLayers([])
      return
    }

    const key = seq.current
    seq.current += 1
    setLayers((prev) => [...prev.slice(-1), { key, src }])

    const timer = window.setTimeout(() => {
      setLayers((prev) => prev.filter((l) => l.key === key))
    }, 720)

    return () => window.clearTimeout(timer)
  }, [src])

  if (layers.length === 0) return null

  return (
    <div
      className={cn(
        variant === 'stage' ? 'stage-backdrop' : 'app-backdrop',
        className,
      )}
      aria-hidden
    >
      {layers.map((layer) => (
        <img key={layer.key} src={layer.src} alt="" className="backdrop-layer" />
      ))}
    </div>
  )
}
