import { Outlet, useLocation } from 'react-router-dom'
import { Backdrop } from '@/ui/Backdrop'
import { useBackdropStore } from '@/lib/backdropStore'
import {
  hasGlobalBackdrop,
  hasNavRail,
  hasTabBar,
  hasTopBar,
  useLayoutTier,
} from '@/lib/useLayoutTier'
import { FloatingNav, NavRail, TabBar, TopBar } from './Nav'

const TITLES: Record<string, string> = {
  '/': '正在播放',
  '/library': '视频仓库',
  '/settings': '设置',
}

export function AppShell() {
  const tier = useLayoutTier()
  const { pathname } = useLocation()
  const backdropSrc = useBackdropStore((s) => s.src)

  return (
    <div className="app-shell" data-tier={tier}>
      {hasGlobalBackdrop(tier) && backdropSrc ? (
        <Backdrop src={backdropSrc} variant="global" />
      ) : null}

      {hasNavRail(tier) ? <NavRail tier={tier} /> : null}

      <div className="app-body">
        {hasTopBar(tier) ? <TopBar title={TITLES[pathname] ?? 'Dideo'} /> : null}
      {tier === 1 ? <FloatingNav /> : null}
        <Outlet />
      </div>

      {hasTabBar(tier) ? <TabBar /> : null}
    </div>
  )
}
