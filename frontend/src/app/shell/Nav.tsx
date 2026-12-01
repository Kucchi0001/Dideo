import { NavLink } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { Library, Play, Settings } from 'lucide-react'
import type { LayoutTier } from '@/types'
import { cn } from '@/lib/cn'
import { getSystem } from '@/lib/api'


export const NAV_ITEMS = [
  { to: '/', label: '播放', icon: Play, end: true },
  { to: '/library', label: '仓库', icon: Library, end: false },
  { to: '/settings', label: '设置', icon: Settings, end: false },
] as const

export function BrandMark({ size = 26 }: { size?: number }) {
  return (
    <img
      src="/brand/icon-64.png"
      alt=""
      width={size}
      height={size}
      draggable={false}
      className="pointer-events-none shrink-0 select-none"
      style={{ width: size, height: size }}
    />
  )
}

/** 侧栏唯一需要的数据：库规模（显示在「仓库」右侧） */
function useRailData(enabled: boolean) {
  const system = useQuery({
    queryKey: ['rail-system'],
    queryFn: getSystem,
    enabled,
    refetchInterval: 30_000,
  })
  return { total: system.data?.db.videoCount ?? 0 }
}

export function NavRail({ tier }: { tier: LayoutTier }) {
  const compact = tier === 3
  const rail = useRailData(!compact)

  return (
    <nav className="nav-rail" aria-label="主导航">
      <div className="nav-shell">
        <div className="nav-brand">
          <BrandMark />
          {!compact && <span className="nav-brand-title">Dideo</span>}
        </div>

        {NAV_ITEMS.map(({ to, label, icon: Icon, end }) => (
          <NavLink
            key={to}
            to={to}
            end={end}
            title={compact ? label : undefined}
            className={({ isActive }) => cn('nav-item', isActive && 'is-active')}
          >
            <Icon size={18} strokeWidth={1.75} />
            {!compact && (
              <>
                <span className="nav-label-text">{label}</span>
                {to === '/library' && rail.total > 0 ? (
                  <span className="nav-count">{rail.total}</span>
                ) : null}
              </>
            )}
          </NavLink>
        ))}


      </div>
    </nav>
  )
}

export function TabBar() {
  return (
    <nav className="tab-bar" aria-label="主导航">
      {NAV_ITEMS.map(({ to, label, icon: Icon, end }) => (
        <NavLink
          key={to}
          to={to}
          end={end}
          className={({ isActive }) => cn('tab-item', isActive && 'is-active')}
        >
          <Icon size={20} strokeWidth={1.75} />
          <span>{label}</span>
        </NavLink>
      ))}
    </nav>
  )
}

export function TopBar({ title }: { title: string }) {
  return (
    <header className="top-bar">
      <BrandMark size={22} />
      <span className="text-[13.5px] font-medium text-fg">{title}</span>
      <div className="flex-1" />
      <nav className="flex items-center gap-1" aria-label="主导航">
        {NAV_ITEMS.slice(1).map(({ to, label, icon: Icon, end }) => (
          <NavLink
            key={to}
            to={to}
            end={end}
            className={({ isActive }) => cn('nav-item h-8 px-2.5', isActive && 'is-active')}
          >
            <Icon size={17} strokeWidth={1.75} />
            <span className="nav-label text-[12.5px]">{label}</span>
          </NavLink>
        ))}
      </nav>
    </header>
  )
}

export function FloatingNav() {
  return (
    <nav className="floating-nav" aria-label="主导航">
      {NAV_ITEMS.map(({ to, label, icon: Icon, end }) => (
        <NavLink
          key={to}
          to={to}
          end={end}
          aria-label={label}
          title={label}
          className={({ isActive }) => cn('icon-btn', isActive && 'is-active')}
        >
          <Icon size={18} strokeWidth={1.75} />
        </NavLink>
      ))}
    </nav>
  )
}
