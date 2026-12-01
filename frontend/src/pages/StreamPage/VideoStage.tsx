/** index-1 / index / index+1 三个位置对 3 取模后互不相同 */
export function slotForEntry(entryIndex: number): number {
  return ((entryIndex % 3) + 3) % 3
}

export function entryIndexForSlot(slot: number, index: number): number | null {
  for (const delta of [0, -1, 1]) {
    const i = index + delta
    if (i >= 0 && slotForEntry(i) === slot) return i
  }
  return null
}

export interface VideoStageProps {
  index: number
  register: (slot: number, el: HTMLVideoElement | null) => void
  handlers: Record<string, unknown>
  muted: boolean
  volume: number
  preloadCount: number
  onEnded: () => void
}

/**
 * 三槽视频池的 DOM 层。
 *
 * 槽位按 index % 3 轮转：index 前进一条时，只有"新的 ahead"那个槽需要换 src，
 * 当前槽与 behind 槽保持不动 —— 这是切换不闪黑的唯一办法。
 */
export function VideoStage({
  index,
  register,
  handlers,
  muted,
  volume,
  preloadCount,
  onEnded,
}: VideoStageProps) {
  return (
    <div className="video-layer">
      {[0, 1, 2].map((slot) => {
        const entryIndex = entryIndexForSlot(slot, index)
        const isActive = entryIndex === index
        const isAhead = entryIndex !== null && entryIndex > index

        return (
          <div
            className="video-slot"
            data-active={isActive || undefined}
            key={slot}
            style={{ zIndex: isActive ? 2 : 1 }}
          >
            <video
              ref={(el) => register(slot, el)}
              className="video-el"
              muted={muted}
              playsInline
              preload={isActive || (isAhead && preloadCount > 0) ? 'auto' : 'none'}
              controls={false}
              disablePictureInPicture
              {...(isActive ? handlers : {})}
              onEnded={isActive ? onEnded : undefined}
              onLoadedData={(event) => {
                event.currentTarget.volume = volume
              }}
            />
          </div>
        )
      })}
    </div>
  )
}
