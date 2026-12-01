import { useEffect, useState } from 'react'
import type { LayoutTier } from '@/types'

/**
 * 六个布局档（docs/06-layout.md §1）。
 *
 * 用 matchMedia 而不是 innerWidth 比较：媒体查询列表与
 * src/styles/layout.css 里的 @media 逐字一致，
 * 保证"CSS 说的档位"和"JS 说的档位"永远是同一个。
 */
const QUERIES: Array<{ query: string; tier: LayoutTier }> = [
  { query: '(min-width: 1920px) and (min-height: 720px)', tier: 5 },
  { query: '(min-width: 1440px) and (min-height: 640px)', tier: 4 },
  { query: '(min-width: 1024px) and (min-height: 600px)', tier: 3 },
  { query: '(min-width: 640px) and (min-height: 560px)', tier: 2 },
  { query: '(orientation: landscape) and (max-height: 559px)', tier: 1 },
]

function readTier(): LayoutTier {
  if (typeof window === 'undefined' || !window.matchMedia) return 4
  for (const { query, tier } of QUERIES) {
    if (window.matchMedia(query).matches) return tier
  }
  return 0
}

export function useLayoutTier(): LayoutTier {
  const [tier, setTier] = useState<LayoutTier>(readTier)

  useEffect(() => {
    const lists = QUERIES.map(({ query }) => window.matchMedia(query))
    const update = () => setTier(readTier())
    lists.forEach((m) => m.addEventListener('change', update))
    window.addEventListener('orientationchange', update)
    return () => {
      lists.forEach((m) => m.removeEventListener('change', update))
      window.removeEventListener('orientationchange', update)
    }
  }, [])

  return tier
}

/** T3 及以上才有左侧导航栏 */
export function hasNavRail(tier: LayoutTier): boolean {
  return tier >= 3
}

/** T0 才有底部 Tab 条 */
export function hasTabBar(tier: LayoutTier): boolean {
  return tier === 0
}

/** T2 才有顶部栏 */
export function hasTopBar(tier: LayoutTier): boolean {
  return tier === 2
}

/** T3 及以上启用全视口背景层（T0–T2 关闭以省 GPU） */
export function hasGlobalBackdrop(tier: LayoutTier): boolean {
  return tier >= 3
}
