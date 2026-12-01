import { cn } from '@/lib/cn'

export function Skeleton({
  className,
  style,
}: {
  className?: string
  style?: React.CSSProperties
}) {
  return <div className={cn('skeleton', className)} style={style} aria-hidden />
}

/** 卡片骨架：与真实卡片同尺寸，避免布局跳动 */
export function CardSkeleton() {
  return (
    <div className="flex flex-col gap-2">
      <Skeleton className="aspect-[3/4] w-full rounded-[var(--radius-md)]" />
      <Skeleton className="h-3.5 w-[78%]" />
      <Skeleton className="h-2.5 w-[46%]" />
    </div>
  )
}

export function CardSkeletonGrid({ count = 12 }: { count?: number }) {
  return (
    <div className="video-grid">
      {Array.from({ length: count }, (_, i) => (
        <CardSkeleton key={i} />
      ))}
    </div>
  )
}
