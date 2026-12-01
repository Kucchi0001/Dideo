import type { Video } from '@/types'

export class ApiError extends Error {
  status: number
  code: string
  detail: unknown

  constructor(status: number, code: string, message: string, detail?: unknown) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.detail = detail
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  let response: Response
  try {
    response = await fetch(path, {
      ...init,
      headers: {
        ...(init?.body ? { 'Content-Type': 'application/json' } : {}),
        ...init?.headers,
      },
    })
  } catch (cause) {
    throw new ApiError(0, 'NETWORK', '网络连接失败', cause)
  }

  if (!response.ok) {
    let code = `HTTP_${response.status}`
    let message = response.statusText || '请求失败'
    let detail: unknown = null
    try {
      const payload = (await response.json()) as {
        error?: { code?: string; message?: string; detail?: unknown }
      }
      if (payload?.error) {
        code = payload.error.code ?? code
        message = payload.error.message ?? message
        detail = payload.error.detail ?? null
      }
    } catch {
      /* 非 JSON 错误体，保留状态码信息 */
    }
    throw new ApiError(response.status, code, message, detail)
  }

  if (response.status === 204) return undefined as T
  return (await response.json()) as T
}

/* ─────────────────────────── 视频 ─────────────────────────── */

export interface VideoListParams {
  q?: string
  status?: 'ok' | 'missing' | 'error' | 'all'
  playable?: boolean
  rootId?: number
  sort?: 'indexedAt' | 'title' | 'size' | 'duration' | 'mtime' | 'played'
  order?: 'asc' | 'desc'
  offset?: number
  limit?: number
}

export interface VideoListResult {
  items: Video[]
  total: number
  nextCursor: string | null
}

export function listVideos(params: VideoListParams = {}): Promise<VideoListResult> {
  const search = new URLSearchParams()
  if (params.q) search.set('q', params.q)
  if (params.status) search.set('status', params.status)
  if (params.playable) search.set('playable', 'true')
  if (params.rootId != null) search.set('rootId', String(params.rootId))
  if (params.sort) search.set('sort', params.sort)
  if (params.order) search.set('order', params.order)
  if (params.offset != null) search.set('offset', String(params.offset))
  if (params.limit != null) search.set('limit', String(params.limit))
  return request<VideoListResult>(`/api/videos?${search}`)
}

export function getVideo(id: number): Promise<Video> {
  return request<Video>(`/api/videos/${id}`)
}

export function setTitle(id: number, title: string): Promise<Video> {
  return request<Video>(`/api/videos/${id}`, {
    method: 'PATCH',
    body: JSON.stringify({ title }),
  })
}

export function deleteVideo(
  id: number,
  mode: 'record' | 'file',
  confirmName?: string,
): Promise<{ deleted: number; mode: string; fileRemoved: boolean }> {
  return request(`/api/videos/${id}?mode=${mode}`, {
    method: 'DELETE',
    body: mode === 'file' ? JSON.stringify({ confirmName }) : undefined,
  })
}

export function regenerateCover(id: number): Promise<{ queued: boolean }> {
  return request(`/api/videos/${id}/cover`, { method: 'POST' })
}

export function warmupCovers(ids: number[]): Promise<{
  accepted: number
  alreadyReady: number
  ignored: number
}> {
  if (ids.length === 0) {
    return Promise.resolve({ accepted: 0, alreadyReady: 0, ignored: 0 })
  }
  return request('/api/covers/warmup', {
    method: 'POST',
    body: JSON.stringify({ ids }),
  })
}

/* ─────────────────────────── 流 ───────────────────────────── */

export interface StreamPool {
  total: number
  eligible: number
  window: number
  degraded: 'none' | 'relaxedExclude' | 'relaxedRecent' | 'allowRepeat'
}

export function streamNext(
  limit = 8,
  exclude: number[] = [],
  rootId?: number,
): Promise<{ items: Video[]; pool: StreamPool }> {
  const search = new URLSearchParams({ limit: String(limit) })
  if (exclude.length) search.set('exclude', exclude.join(','))
  if (rootId != null) search.set('rootId', String(rootId))
  return request(`/api/stream/next?${search}`)
}

export function postHistory(
  videoId: number,
  position: number,
  watched: number,
): Promise<void> {
  return request<void>('/api/history', {
    method: 'POST',
    body: JSON.stringify({ videoId, position, watched }),
  })
}

export interface HistoryItem {
  video: Video
  playedAt: string
  position: number | null
}

export function listHistory(limit = 5): Promise<{ items: HistoryItem[]; nextCursor: string | null }> {
  return request(`/api/history?limit=` + limit)
}

export function sendHistoryBeacon(videoId: number, position: number, watched: number): void {
  const body = JSON.stringify({ videoId, position, watched })
  if (typeof navigator !== 'undefined' && 'sendBeacon' in navigator) {
    navigator.sendBeacon('/api/history', new Blob([body], { type: 'application/json' }))
  }
}

/* ─────────────────────────── 扫描 ─────────────────────────── */

export interface ScanStatus {
  running: boolean
  jobId: number | null
  phase: string | null
  totalFiles: number
  processed: number
  added: number
  updated: number
  missing: number
  failed: number
  message: string | null
  startedAt: string | null
}

export function getScanStatus(): Promise<ScanStatus> {
  return request('/api/scan/status')
}

export function startScan(rootId?: number): Promise<{ jobId: number; state: string }> {
  return request('/api/scan', {
    method: 'POST',
    body: JSON.stringify({ rootId: rootId ?? null, scope: rootId ? 'root' : 'all' }),
  })
}

export interface ScanRoot {
  id: number
  path: string
  label: string | null
  recursive: boolean
  enabled: boolean
  videoCount: number
  lastScanAt: string | null
}

export function getScanRoots(): Promise<{ items: ScanRoot[] }> {
  return request('/api/scan/roots')
}

export function addRoot(path: string, label?: string): Promise<{ id: number }> {
  return request('/api/scan/roots', {
    method: 'POST',
    body: JSON.stringify({ path, label: label ?? null }),
  })
}

export function patchRoot(
  id: number,
  patch: { enabled?: boolean; label?: string | null },
): Promise<{ id: number }> {
  return request('/api/scan/roots/' + String(id), {
    method: 'PATCH',
    body: JSON.stringify(patch),
  })
}

export function removeRoot(id: number): Promise<{ removed: number }> {
  return request('/api/scan/roots/' + String(id) + '?confirm=true', { method: 'DELETE' })
}

export interface ScanJob {
  id: number
  state: string
  phase: string | null
  totalFiles: number
  added: number
  updated: number
  missing: number
  failed: number
  error: string | null
  startedAt: string | null
  finishedAt: string | null
}

export function getScanJobs(limit = 10): Promise<{ items: ScanJob[] }> {
  return request(`/api/scan/jobs?limit=${limit}`)
}

/* ─────────────────────────── 设置 ─────────────────────────── */

export interface AppSettings {
  media: {
    roots: string[]
    scanOnStart: boolean
    coverTimeStrategy: string
    coverTimePercent: number
    coverTimeFixed: number
    coverLongEdge: number
  }
  playback: {
    autoplay: boolean
    mutedByDefault: boolean
    volume: number
    preloadCount: number
    loop: boolean
    advanceOnEnd: boolean
    doubleTapSeekSeconds: number
    keyboardEnabled: boolean
    wheelEnabled: boolean
  }
  library: {
    defaultSort: string
    cardRatio: 'portrait' | 'original'
    showFilename: boolean
  }
  history: { enabled: boolean; keep: number }
  transcode: { maxCacheMb: number; preset: string; crf: number }
}

export function getSettings(): Promise<AppSettings> {
  return request('/api/settings')
}

export function putSettings(patch: Partial<AppSettings>): Promise<AppSettings> {
  return request('/api/settings', {
    method: 'PUT',
    body: JSON.stringify(patch),
  })
}

/* ─────────────────────────── 系统 ─────────────────────────── */

export interface SystemInfo {
  version: string
  apiVersion: number
  uptimeSeconds: number
  db: {
    sizeBytes: number
    walSizeBytes: number
    videoCount: number
    missingCount: number
    readyCount: number
    pendingCount: number
    eventCount: number
  }
  storage: {
    coversBytes: number
    transcodeBytes: number
    diskTotalBytes: number
    diskFreeBytes: number
  }
  tools: { ffmpeg: string | null; ffprobe: string | null }
  runtime: { python: string; platform: string }
  config: {
    videoRoots: string[]
    mediaWorkers: number
    scanOnStart: boolean
    authRequired: boolean
  }
  paths: Record<string, string>
}

export function getSystem(): Promise<SystemInfo> {
  return request('/api/system')
}

export function cleanup(
  target: 'transcodeCache' | 'missingRecords' | 'history',
): Promise<{ removed: number; freedBytes: number }> {
  return request(`/api/system/cleanup?target=${target}`, { method: 'POST' })
}

/* ─────────────────────────── 认证 ─────────────────────────── */

export interface AuthState {
  required: boolean
  authed: boolean
}

export function getAuthState(): Promise<AuthState> {
  return request('/api/auth/state')
}

export function login(password: string): Promise<{ ok: boolean }> {
  return request('/api/auth/login', {
    method: 'POST',
    body: JSON.stringify({ password }),
  })
}

export function logout(): Promise<{ ok: boolean }> {
  return request('/api/auth/logout', { method: 'POST' })
}
