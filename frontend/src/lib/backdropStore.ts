import { create } from 'zustand'

/**
 * 全视口背景图（T3+）。由 StreamPage 写入，AppShell 消费。
 * 单独抽出来的唯一理由：背景层在 AppShell 层，而"当前视频"是 StreamPage 的状态。
 */
interface BackdropState {
  src: string | null
  setSrc: (src: string | null) => void
}

export const useBackdropStore = create<BackdropState>((set) => ({
  src: null,
  setSrc: (src) => set({ src }),
}))
