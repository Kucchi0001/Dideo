import { create } from 'zustand'
import { getSettings, putSettings, type AppSettings } from '@/lib/api'

export type Prefs = AppSettings

function merge(base: AppSettings, patch: Partial<AppSettings>): AppSettings {
  const out: Record<string, unknown> = { ...base }
  for (const [section, values] of Object.entries(patch)) {
    if (values && typeof values === 'object') {
      out[section] = { ...(out[section] as object), ...(values as object) }
    }
  }
  return out as unknown as AppSettings
}

interface PrefsState {
  settings: Prefs | null
  ready: boolean
  error: string | null
  load: () => Promise<void>
  update: (patch: Partial<Prefs>) => Promise<void>
}

/**
 * 全局设置。App 启动时 load 一次，所有页面从这里读。
 *
 * 这是"设置页写进去的值真的影响行为"的唯一通路：
 * StreamPage 读 playback.*，LibraryPage 读 library.*，
 * 后端 worker 读 media.*（走 services/prefs.py）。
 */
export const usePrefs = create<PrefsState>((set, get) => ({
  settings: null,
  ready: false,
  error: null,

  load: async () => {
    try {
      const settings = await getSettings()
      set({ settings, ready: true, error: null })
    } catch (cause) {
      set({
        ready: true,
        error: cause instanceof Error ? cause.message : '加载设置失败',
      })
    }
  },

  update: async (patch) => {
    const previous = get().settings
    if (previous) set({ settings: merge(previous, patch) })
    try {
      const next = await putSettings(patch)
      set({ settings: next, error: null })
    } catch (cause) {
      if (previous) set({ settings: previous })
      set({ error: cause instanceof Error ? cause.message : '保存设置失败' })
    }
  },
}))

/* 便捷读法：未加载完成时给出安全默认值，避免首帧闪烁 */
export function usePlaybackPrefs() {
  const s = usePrefs((x) => x.settings)
  return {
    autoplay: s?.playback.autoplay ?? true,
    mutedByDefault: s?.playback.mutedByDefault ?? true,
    volume: s?.playback.volume ?? 0.8,
    preloadCount: s?.playback.preloadCount ?? 1,
    advanceOnEnd: s?.playback.advanceOnEnd ?? true,
    keyboardEnabled: s?.playback.keyboardEnabled ?? true,
    wheelEnabled: s?.playback.wheelEnabled ?? true,
  }
}

export function useLibraryPrefs() {
  const s = usePrefs((x) => x.settings)
  return {
    defaultSort: s?.library.defaultSort ?? 'indexedAt',
    cardRatio: s?.library.cardRatio ?? 'portrait',
    showFilename: s?.library.showFilename ?? true,
  }
}
