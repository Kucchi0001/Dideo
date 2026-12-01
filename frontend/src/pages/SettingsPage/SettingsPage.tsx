import type { ReactNode } from 'react'
import {
  AlertTriangle,
  Database,
  FolderOpen,
  FolderPlus,
  HardDrive,
  ImageIcon,
  Info,
  Loader2,
  MonitorPlay,
  Palette,
  RefreshCw,
  Trash2,
} from 'lucide-react'
import { useCallback, useEffect, useRef, useState } from 'react'
import {
  addRoot,
  cleanup,
  getScanJobs,
  getScanRoots,
  getScanStatus,
  getSystem,
  listVideos,
  patchRoot,
  removeRoot,
  startScan,
  warmupCovers,
  type AppSettings,
  type ScanJob,
  type ScanRoot,
  type ScanStatus,
  type SystemInfo,
} from '@/lib/api'
import { usePrefs } from '@/lib/prefsStore'
import { formatBytes, formatRelative } from '@/lib/format'
import { Badge, Chip } from '@/ui/Badge'
import { Button } from '@/ui/Button'
import { Input } from '@/ui/Input'
import { Meter } from '@/ui/Meter'
import { Skeleton } from '@/ui/Skeleton'
import { Switch } from '@/ui/Switch'

/** 一行设置。label 自己说明一切，不再挂解释小字。 */
function Row({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="settings-row">
      <span className="settings-row-label">{label}</span>
      <div className="shrink-0">{children}</div>
    </div>
  )
}

function Group({
  id,
  icon,
  title,
  children,
}: {
  id: string
  icon: ReactNode
  title: string
  children: ReactNode
}) {
  return (
    <section id={id} style={{ scrollMarginTop: 24 }}>
      <div className="settings-card">
        <div className="settings-card-head">
          {icon}
          <h2>{title}</h2>
        </div>
        {children}
      </div>
    </section>
  )
}

const SECTIONS = [
  { id: 'settings-media', label: '媒体', icon: FolderOpen },
  { id: 'settings-playback', label: '播放', icon: MonitorPlay },
  { id: 'settings-appearance', label: '外观', icon: Palette },
  { id: 'settings-data', label: '数据', icon: Database },
  { id: 'settings-system', label: '系统', icon: HardDrive },
] as const

function RootRow({
  root,
  scanning,
  onScan,
  onToggle,
  onRemove,
  busy,
}: {
  root: ScanRoot
  scanning: boolean
  onScan: () => void
  onToggle: () => void
  onRemove: () => void
  busy: boolean
}) {
  const [confirming, setConfirming] = useState(false)
  const timer = useRef<number | null>(null)

  useEffect(() => {
    return () => {
      if (timer.current) window.clearTimeout(timer.current)
    }
  }, [])

  const requestRemove = () => {
    if (!confirming) {
      setConfirming(true)
      timer.current = window.setTimeout(() => setConfirming(false), 4000)
      return
    }
    if (timer.current) window.clearTimeout(timer.current)
    setConfirming(false)
    onRemove()
  }

  return (
    <div className="flex items-center justify-between gap-4 px-5 py-[15px] [&+&]:border-t [&+&]:border-t-[color:var(--color-line-soft)]">
      <div className="flex min-w-0 items-baseline gap-2.5">
        <span className="mono truncate text-[12.5px] text-fg">{root.path}</span>
        <span className="num shrink-0 text-[11px] text-fg-mute">{root.videoCount}</span>
        {!root.enabled ? <Badge tone="neutral">停用</Badge> : null}
      </div>

      <div className="flex shrink-0 items-center gap-1">
        <Button
          variant="ghost"
          size="sm"
          onClick={onScan}
          disabled={busy || scanning || !root.enabled}
          icon={
            scanning ? <Loader2 size={12} className="animate-spin" strokeWidth={2.2} /> : undefined
          }
        >
          {scanning ? '扫描中' : '扫描'}
        </Button>
        <Button variant="ghost" size="sm" onClick={onToggle} disabled={busy}>
          {root.enabled ? '停用' : '启用'}
        </Button>
        <Button
          variant={confirming ? 'danger' : 'ghost'}
          size="sm"
          onClick={requestRemove}
          disabled={busy}
          icon={<Trash2 size={12} strokeWidth={2} />}
        >
          {confirming ? '确认' : '移除'}
        </Button>
      </div>
    </div>
  )
}

export function SettingsPage() {
  const settings = usePrefs((s) => s.settings)
  const updatePrefs = usePrefs((s) => s.update)
  const prefsReady = usePrefs((s) => s.ready)

  const [system, setSystem] = useState<SystemInfo | null>(null)
  const [roots, setRoots] = useState<ScanRoot[]>([])
  const [jobs, setJobs] = useState<ScanJob[]>([])
  const [scan, setScan] = useState<ScanStatus | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [regenAll, setRegenAll] = useState(false)
  const [active, setActive] = useState<string>('settings-media')
  const [newPath, setNewPath] = useState('')
  const [addError, setAddError] = useState<string | null>(null)
  const pollRef = useRef<number | null>(null)

  const jumpTo = useCallback((id: string) => {
    const el = document.getElementById(id)
    if (!el) return
    el.scrollIntoView({ behavior: 'smooth', block: 'start' })
    setActive(id)
  }, [])

  useEffect(() => {
    if (!prefsReady) return
    const compute = () => {
      const threshold = 140
      let current: string = SECTIONS[0].id
      for (const section of SECTIONS) {
        const el = document.getElementById(section.id)
        if (!el) continue
        if (el.getBoundingClientRect().top <= threshold) current = section.id
      }
      setActive(current)
    }
    compute()
    window.addEventListener('scroll', compute, { passive: true })
    window.addEventListener('resize', compute)
    return () => {
      window.removeEventListener('scroll', compute)
      window.removeEventListener('resize', compute)
    }
  }, [prefsReady])

  const refresh = useCallback(async () => {
    try {
      const [sys, r, j, st] = await Promise.all([
        getSystem(),
        getScanRoots(),
        getScanJobs(5),
        getScanStatus(),
      ])
      setSystem(sys)
      setRoots(r.items)
      setJobs(j.items)
      setScan(st)
      setError(null)
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '加载失败')
    }
  }, [])

  useEffect(() => {
    void refresh()
  }, [refresh])

  useEffect(() => {
    if (!scan?.running) {
      if (pollRef.current) {
        window.clearInterval(pollRef.current)
        pollRef.current = null
      }
      return
    }
    if (pollRef.current) return
    pollRef.current = window.setInterval(async () => {
      try {
        const next = await getScanStatus()
        setScan(next)
        if (!next.running) {
          window.clearInterval(pollRef.current!)
          pollRef.current = null
          if (next.message) flash(next.message)
          void refresh()
        }
      } catch {
        /* 轮询失败不打断界面 */
      }
    }, 1200)
    return () => {
      if (pollRef.current) {
        window.clearInterval(pollRef.current)
        pollRef.current = null
      }
    }
  }, [scan?.running, refresh])

  const patch = useCallback(
    (section: keyof AppSettings, key: string, value: boolean | number | string) => {
      void updatePrefs({ [section]: { [key]: value } } as Partial<AppSettings>)
    },
    [updatePrefs],
  )

  const flash = (msg: string) => {
    setNotice(msg)
    window.setTimeout(() => setNotice(null), 3200)
  }

  const runAction = async (fn: () => Promise<void>, okMessage?: string) => {
    setBusy(true)
    try {
      await fn()
      if (okMessage) flash(okMessage)
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '操作失败')
    } finally {
      setBusy(false)
    }
  }

  const onScanAll = () =>
    runAction(async () => {
      await startScan()
      setScan(await getScanStatus())
    })

  const onScanOne = (rootId: number) =>
    runAction(async () => {
      await startScan(rootId)
      setScan(await getScanStatus())
    })

  const onToggleRoot = (root: ScanRoot) =>
    runAction(async () => {
      await patchRoot(root.id, { enabled: !root.enabled })
      await refresh()
    })

  const onRemoveRoot = (root: ScanRoot) =>
    runAction(async () => {
      await removeRoot(root.id)
      await refresh()
      flash(`已移除 ${root.path}`)
    })

  const onAddRoot = async () => {
    const path = newPath.trim()
    if (!path) return
    setBusy(true)
    setAddError(null)
    try {
      await addRoot(path)
      setNewPath('')
      await refresh()
      flash('目录已添加，点「扫描」开始索引')
    } catch (cause) {
      setAddError(cause instanceof Error ? cause.message : '添加失败')
    } finally {
      setBusy(false)
    }
  }

  const onRegenerateAll = useCallback(async () => {
    setRegenAll(true)
    try {
      let offset = 0
      for (let round = 0; round < 40; round += 1) {
        const page = await listVideos({ status: 'ok', limit: 40, offset })
        if (page.items.length === 0) break
        await warmupCovers(page.items.map((v) => v.id))
        offset += page.items.length
        if (offset >= page.total) break
      }
      await refresh()
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '批量生成失败')
    } finally {
      setRegenAll(false)
    }
  }, [refresh])

  const onCleanup = () =>
    runAction(async () => {
      await cleanup('transcodeCache')
      await refresh()
    })

  if (!prefsReady || !settings || !system) {
    return (
      <div className="settings-layout">
        <div className="flex flex-col gap-4">
          <Skeleton className="h-8 w-40" />
          <Skeleton className="h-40 w-full rounded-[var(--radius-lg)]" />
          <Skeleton className="h-52 w-full rounded-[var(--radius-lg)]" />
        </div>
      </div>
    )
  }

  const pending = system.db.pendingCount
  const total = system.db.videoCount || 1
  const progress = ((total - pending) / total) * 100
  const allowedRoots = settings.media.roots

  return (
    <div
      className="settings-layout"
      style={{ paddingBottom: 'calc(var(--tab-h) + var(--safe-bottom) + 40px)' }}
    >
      <aside className="hidden lg:flex lg:flex-col lg:gap-1 lg:sticky lg:top-5 lg:self-start">
        {SECTIONS.map(({ id, label, icon: Icon }) => (
          <button
            key={id}
            type="button"
            onClick={() => jumpTo(id)}
            className="settings-nav-item"
            aria-current={active === id ? 'true' : undefined}
          >
            <Icon size={15} strokeWidth={1.75} />
            {label}
          </button>
        ))}
      </aside>

      <div className="flex flex-col gap-7">
        <h1 className="page-title">设置</h1>

        {error ? (
          <div className="flex items-start gap-2 rounded-[var(--radius-sm)] border border-[rgb(226_88_91_/_0.25)] bg-[rgb(226_88_91_/_0.1)] px-3 py-2 text-[12px] text-[var(--color-danger)]">
            <AlertTriangle size={14} strokeWidth={1.9} className="mt-0.5 shrink-0" />
            <span className="flex-1">{error}</span>
            <button type="button" onClick={() => setError(null)} className="shrink-0 underline">
              关闭
            </button>
          </div>
        ) : null}

        {notice ? (
          <div className="rounded-[var(--radius-sm)] border border-[rgb(95_191_138_/_0.25)] bg-[rgb(95_191_138_/_0.1)] px-3 py-2 text-[12px] text-[var(--color-ok)]">
            {notice}
          </div>
        ) : null}

        {/* ── 媒体 ── */}
        <Group id="settings-media" icon={<FolderOpen size={16} strokeWidth={1.75} />} title="媒体">
          <div className="flex items-center justify-between gap-3 border-b border-[color:var(--color-line-soft)] px-5 py-[14px]">
            <span className="text-[13.5px] text-fg">目录</span>
            <Button
              variant={scan?.running ? 'ghost' : 'secondary'}
              size="sm"
              onClick={() => void onScanAll()}
              disabled={busy || scan?.running}
              icon={
                scan?.running ? (
                  <Loader2 size={13} className="animate-spin" strokeWidth={2} />
                ) : (
                  <RefreshCw size={13} strokeWidth={2} />
                )
              }
            >
              {scan?.running ? '扫描中…' : '全部扫描'}
            </Button>
          </div>

          {roots.length === 0 ? (
            <div className="px-5 py-6 text-center text-[12.5px] text-fg-mute">没有扫描目录</div>
          ) : (
            roots.map((root) => (
              <RootRow
                key={root.id}
                root={root}
                scanning={Boolean(
                  scan?.running && scan.message?.includes(root.path.split('/').pop() ?? ''),
                )}
                onScan={() => void onScanOne(root.id)}
                onToggle={() => void onToggleRoot(root)}
                onRemove={() => void onRemoveRoot(root)}
                busy={busy}
              />
            ))
          )}

          <div className="border-t border-[color:var(--color-line-soft)] px-5 py-[17px]">
            <div className="px-5 py-[17px]">
              <div className="flex items-center justify-between gap-4">
                <span className="settings-row-label">添加目录</span>
                <div className="flex min-w-0 flex-1 justify-end gap-2">
                  <Input
                    value={newPath}
                    onChange={(e) => setNewPath(e.target.value)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter') void onAddRoot()
                    }}
                    placeholder={allowedRoots[0] ? allowedRoots[0] + '/子目录' : '/videos'}
                    aria-invalid={addError ? true : undefined}
                  />
                  <Button
                    variant="secondary"
                    size="sm"
                    onClick={() => void onAddRoot()}
                    disabled={busy || !newPath.trim()}
                    icon={<FolderPlus size={13} strokeWidth={2} />}
                  >
                    添加
                  </Button>
                </div>
              </div>
              {addError ? (
                <p className="mt-2 text-[11.5px] text-[var(--color-danger)]">{addError}</p>
              ) : allowedRoots.length === 0 ? (
                <p className="mt-2 text-[11.5px] text-fg-mute">
                  容器里还没有挂载视频目录 —— 先给容器加
                  <code className="mono mx-1 text-fg-dim">-v /宿主机路径:/videos:ro</code>
                  再回来添加。
                </p>
              ) : null}
            </div>
          </div>

          <Row label="启动时自动扫描">
            <Switch
              checked={settings.media.scanOnStart}
              onChange={(v) => void patch('media', 'scanOnStart', v)}
              label="启动时自动扫描"
            />
          </Row>

          <Row label="封面长边">
            <div className="flex items-center gap-1">
              {[480, 720, 1080].map((edge) => (
                <Chip
                  key={edge}
                  active={settings.media.coverLongEdge === edge}
                  onClick={() => void patch('media', 'coverLongEdge', edge)}
                >
                  {edge}
                </Chip>
              ))}
            </div>
          </Row>

          <Row label="重新生成全部封面">
            <Button
              variant="ghost"
              size="sm"
              onClick={() => void onRegenerateAll()}
              disabled={busy || regenAll}
              icon={
                regenAll ? (
                  <Loader2 size={13} className="animate-spin" strokeWidth={2} />
                ) : (
                  <ImageIcon size={13} strokeWidth={2} />
                )
              }
            >
              {regenAll ? '排队中…' : '重新生成'}
            </Button>
          </Row>

          {scan?.running ? (
            <div className="px-5 pb-4 pt-3">
              <Meter value={scan.totalFiles ? (scan.processed / scan.totalFiles) * 100 : 8} />
            </div>
          ) : null}
        </Group>

        {/* ── 播放 ── */}
        <Group
          id="settings-playback"
          icon={<MonitorPlay size={16} strokeWidth={1.75} />}
          title="播放"
        >
          <Row label="自动播放">
            <Switch
              checked={settings.playback.autoplay}
              onChange={(v) => void patch('playback', 'autoplay', v)}
              label="自动播放"
            />
          </Row>
          <Row label="默认静音">
            <Switch
              checked={settings.playback.mutedByDefault}
              onChange={(v) => void patch('playback', 'mutedByDefault', v)}
              label="默认静音"
            />
          </Row>
          <Row label="播完自动进入下一条">
            <Switch
              checked={settings.playback.advanceOnEnd}
              onChange={(v) => void patch('playback', 'advanceOnEnd', v)}
              label="播完自动前进"
            />
          </Row>
          <Row label="键盘与滚轮切换">
            <Switch
              checked={settings.playback.keyboardEnabled}
              onChange={(v) => void patch('playback', 'keyboardEnabled', v)}
              label="键盘与滚轮切换"
            />
          </Row>
          <Row label="预加载数量">
            <div className="flex items-center gap-1">
              {[0, 1, 2].map((n) => (
                <Chip
                  key={n}
                  active={settings.playback.preloadCount === n}
                  onClick={() => void patch('playback', 'preloadCount', n)}
                >
                  {n}
                </Chip>
              ))}
            </div>
          </Row>
        </Group>

        {/* ── 外观 ── */}
        <Group
          id="settings-appearance"
          icon={<Palette size={16} strokeWidth={1.75} />}
          title="外观"
        >
          <Row label="按原始比例排列">
            <Switch
              checked={settings.library.cardRatio === 'original'}
              onChange={(v) => void patch('library', 'cardRatio', v ? 'original' : 'portrait')}
              label="按原始比例排列"
            />
          </Row>
          <Row label="显示文件名">
            <Switch
              checked={settings.library.showFilename}
              onChange={(v) => void patch('library', 'showFilename', v)}
              label="显示文件名"
            />
          </Row>
        </Group>

        {/* ── 数据 ── */}
        <Group id="settings-data" icon={<Database size={16} strokeWidth={1.75} />} title="数据">
          <Row label="已索引">
            <span className="num text-[12.5px] text-fg-dim">{system.db.videoCount}</span>
          </Row>
          <Row label="封面就绪">
            <span className="num text-[12.5px] text-fg-dim">
              {system.db.readyCount} / {system.db.videoCount}
            </span>
          </Row>
          {pending > 0 ? (
            <div className="px-5 pb-4 pt-1">
              <Meter value={progress} />
            </div>
          ) : null}
          <Row label="数据库">
            <span className="num text-[12.5px] text-fg-dim">{formatBytes(system.db.sizeBytes)}</span>
          </Row>
          <Row label="封面">
            <span className="num text-[12.5px] text-fg-dim">
              {formatBytes(system.storage.coversBytes)}
            </span>
          </Row>
          <Row label="清理转码缓存">
            <Button variant="ghost" size="sm" onClick={() => void onCleanup()} disabled={busy}>
              清理
            </Button>
          </Row>
        </Group>

        {/* ── 系统 ── */}
        <Group id="settings-system" icon={<HardDrive size={16} strokeWidth={1.75} />} title="系统">
          <Row label="版本">
            <Badge tone="neutral">{system.version}</Badge>
          </Row>
          <Row label="Python">
            <span className="num text-[12.5px] text-fg-dim">{system.runtime.python}</span>
          </Row>
          <Row label="FFmpeg">
            <span className="num text-[12.5px] text-fg-dim">{system.tools.ffmpeg ?? '未安装'}</span>
          </Row>
          <Row label="磁盘剩余">
            <span className="num text-[12.5px] text-fg-dim">
              {formatBytes(system.storage.diskFreeBytes)} /{' '}
              {formatBytes(system.storage.diskTotalBytes)}
            </span>
          </Row>
          <Row label="访问口令">
            <Badge tone={system.config.authRequired ? 'ok' : 'warn'}>
              {system.config.authRequired ? '已启用' : '未设置'}
            </Badge>
          </Row>
        </Group>

        {jobs.length > 0 ? (
          <Group id="settings-history" icon={<Info size={16} strokeWidth={1.75} />} title="扫描记录">
            {jobs.map((job) => (
              <Row key={job.id} label={'#' + job.id + ' · ' + formatRelative(job.startedAt)}>
                <span className="flex items-center gap-2">
                  <span className="num text-[11px] text-fg-mute">
                    +{job.added} / ~{job.updated} / -{job.missing}
                  </span>
                  <Badge
                    tone={
                      job.state === 'done' ? 'ok' : job.state === 'failed' ? 'danger' : 'neutral'
                    }
                  >
                    {job.state}
                  </Badge>
                </span>
              </Row>
            ))}
          </Group>
        ) : null}
      </div>
    </div>
  )
}
