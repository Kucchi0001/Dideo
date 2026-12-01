export type PlayableState = 'yes' | 'no_browser' | 'transcoded' | 'unknown'
export type VideoStatus = 'ok' | 'missing' | 'error'
export type MediaState = 'pending' | 'probed' | 'ready' | 'failed'

export interface Video {
  id: number
  title: string
  filename: string
  relPath: string
  rootId: number
  ext: string
  sizeBytes: number
  duration: number | null
  width: number | null
  height: number | null
  aspectRatio: number | null
  fps: number | null
  container: string | null
  vcodec: string | null
  acodec: string | null
  playable: PlayableState
  status: VideoStatus
  mediaState: MediaState
  coverUrl: string | null
  streamUrl: string
  mtime: string
  indexedAt: string
  playedCount: number
  lastPlayedAt: string | null
}

export type LayoutTier = 0 | 1 | 2 | 3 | 4 | 5
