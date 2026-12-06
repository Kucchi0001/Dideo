/** 时长：47 → 0:47，3725 → 1:02:05 */
export function formatDuration(seconds: number | null): string {
  if (seconds == null || !Number.isFinite(seconds) || seconds < 0) return '--:--'
  const total = Math.round(seconds)
  const h = Math.floor(total / 3600)
  const m = Math.floor((total % 3600) / 60)
  const s = total % 60
  const pad = (n: number) => String(n).padStart(2, '0')
  return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${m}:${pad(s)}`
}

/** 字节：1536 → 1.5 KB */
export function formatBytes(bytes: number | null): string {
  if (bytes == null || !Number.isFinite(bytes) || bytes < 0) return '—'
  if (bytes < 1024) return `${bytes} B`
  const units = ['KB', 'MB', 'GB', 'TB']
  let value = bytes / 1024
  let i = 0
  while (value >= 1024 && i < units.length - 1) {
    value /= 1024
    i += 1
  }
  return `${value < 10 ? value.toFixed(1) : Math.round(value)} ${units[i]}`
}

/** 分辨率：3840×2160 → "3840 × 2160" */
export function formatResolution(
  width: number | null,
  height: number | null,
): string {
  if (!width || !height) return '解析中'
  return `${width} × ${height}`
}

/** 比例：1.7778 → "16:9" */
export function formatRatio(ratio: number | null): string {
  if (ratio == null || !Number.isFinite(ratio) || ratio <= 0) return '—'
  const known: Array<[number, string]> = [
    [16 / 9, '16:9'],
    [4 / 3, '4:3'],
    [9 / 16, '9:16'],
    [3 / 4, '3:4'],
    [1, '1:1'],
    [21 / 9, '21:9'],
    [3 / 2, '3:2'],
    [2 / 3, '2:3'],
  ]
  for (const [value, label] of known) {
    if (Math.abs(ratio - value) < 0.012) return label
  }
  return ratio.toFixed(2)
}

/** 相对时间：刚刚 / 3 分钟前 / 昨天 */
export function formatRelative(iso: string | null): string {
  if (!iso) return '—'
  const then = new Date(iso).getTime()
  if (Number.isNaN(then)) return '—'
  const diff = Date.now() - then
  const min = Math.floor(diff / 60000)
  if (min < 1) return '刚刚'
  if (min < 60) return `${min} 分钟前`
  const hour = Math.floor(min / 60)
  if (hour < 24) return `${hour} 小时前`
  const day = Math.floor(hour / 24)
  if (day === 1) return '昨天'
  if (day < 30) return `${day} 天前`
  return new Date(iso).toLocaleDateString('zh-CN')
}
/**
 * 精确到百分之一秒的时长，用于拖动进度条时的时间提示。
 *
 * 逐帧定位需要看到小数位：24fps 下一帧是 41ms，只显示到秒根本对不准。
 * 超过一小时的素材用 h:mm:ss.dd。
 */
export function formatPrecise(seconds: number | null): string {
  if (seconds === null || !Number.isFinite(seconds) || seconds < 0) return '0:00.00'
  const cs = Math.floor((seconds % 1) * 100)
  const total = Math.floor(seconds)
  const s = total % 60
  const m = Math.floor(total / 60) % 60
  const h = Math.floor(total / 3600)
  const csText = String(cs).padStart(2, '0')
  if (h > 0) {
    return `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}.${csText}`
  }
  return `${m}:${String(s).padStart(2, '0')}.${csText}`
}