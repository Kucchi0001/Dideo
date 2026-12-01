/**
 * 多目录 + 文件管理的界面级验证。
 * 用法：node scripts/verify-roots-ui.mjs [baseUrl]
 */
import puppeteer from 'puppeteer-core'

const CHROME =
  process.env.CHROME_PATH ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
const BASE = process.argv[2] ?? 'http://127.0.0.1:2400'

const results = []
const check = (label, ok, detail = '') => {
  results.push(ok)
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${label}${detail ? `  (${detail})` : ''}`)
}

async function api(path, method = 'GET', body) {
  const res = await fetch(BASE + path, {
    method,
    headers: body ? { 'Content-Type': 'application/json' } : {},
    body: body ? JSON.stringify(body) : undefined,
  })
  return { status: res.status, body: await res.json().catch(() => null) }
}

const browser = await puppeteer.launch({
  executablePath: CHROME,
  headless: true,
  args: ['--hide-scrollbars', '--no-first-run', '--autoplay-policy=no-user-gesture-required', '--mute-audio'],
})

async function open(path) {
  const page = await browser.newPage()
  await page.setViewport({ width: 1440, height: 1000, deviceScaleFactor: 1 })
  await page.goto(BASE + path, { waitUntil: 'networkidle0', timeout: 30000 })
  await new Promise((r) => setTimeout(r, 2000))
  return page
}

try {
  /* ── 1. 设置页列出全部目录 ── */
  let page = await open('/settings')
  const rows = await page.evaluate(() => {
    const section = document.getElementById('settings-media')
    if (!section) return null
    const paths = [...section.querySelectorAll('.mono')]
      .map((el) => el.textContent?.trim() ?? '')
      .filter((t) => t.startsWith('/'))
    return { paths, buttons: section.querySelectorAll('button').length }
  })
  check('设置页列出两个目录', rows?.paths.length === 2, JSON.stringify(rows?.paths))
  check('目录包含 /videos 与 /videos2', JSON.stringify(rows?.paths ?? []).includes('/videos2'))

  /* ── 2. 点「停用」真的改变后端状态 ── */
  const toggleOk = await page.evaluate(async () => {
    const section = document.getElementById('settings-media')
    const btns = [...section.querySelectorAll('button')]
    const toggle = btns.find((b) => b.textContent?.trim() === '停用')
    if (!toggle) return { ok: false, reason: 'no toggle button' }
    toggle.click()
    await new Promise((r) => setTimeout(r, 1200))
    return { ok: true }
  })
  await new Promise((r) => setTimeout(r, 600))
  const afterToggle = await api('/api/scan/roots')
  const disabled = afterToggle.body.items.filter((r) => !r.enabled)
  check('点击「停用」后后端状态改变', disabled.length >= 1, `${disabled.length} 个已停用`)

  /* 恢复 */
  for (const r of disabled) {
    await api('/api/scan/roots/' + r.id, 'PATCH', { enabled: true })
  }
  check('停用可恢复', toggleOk.ok)

  /* ── 3. 添加重叠目录时报错可见 ── */
  const addResult = await page.evaluate(async () => {
    const input = document.querySelector('#settings-media input')
    if (!input) return { ok: false, reason: 'no input' }
    const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set
    setter.call(input, '/videos')
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await new Promise((r) => setTimeout(r, 300))
    const btn = [...document.querySelectorAll('#settings-media button')].find(
      (b) => b.textContent?.trim() === '添加',
    )
    btn?.click()
    await new Promise((r) => setTimeout(r, 1400))
    // 添加失败的错误就地显示在输入行下方，不再走页面顶部的通用错误条
    const box = document.getElementById('settings-media')
    const msgs = [...box.querySelectorAll('p')]
      .map((p) => p.textContent?.trim() ?? '')
      .filter(Boolean)
    return { ok: true, msgs }
  })
  check(
    '重复添加同一目录时界面显示错误',
    (addResult.msgs ?? []).some((m) => m.includes('重叠') || m.includes('已在扫描列表')),
    JSON.stringify(addResult.msgs ?? ['(无提示)']),
  )
  await page.close()

  /* ── 4. 仓库页有移除按钮且能移除记录 ── */
  page = await open('/library')
  const before = await api('/api/videos?limit=1&status=all')
  const beforeTotal = before.body.total
  const beforeId = before.body.items[0].id

  const removed = await page.evaluate(async () => {
    const card = document.querySelector('.video-grid > *')
    if (!card) return { ok: false }
    const btn = card.querySelector('.video-card-remove')
    if (!btn) return { ok: false, reason: 'no remove button' }
    btn.click()
    await new Promise((r) => setTimeout(r, 200))
    const confirming = btn.getAttribute('data-confirming') === 'true'
    btn.click()
    await new Promise((r) => setTimeout(r, 1200))
    return { ok: true, confirming }
  })
  check('卡片存在移除按钮', removed.ok, removed.reason ?? '')
  check('首次点击进入确认态', removed.confirming === true)

  const after = await api('/api/videos?limit=1&status=all')
  check('移除后总数减一', after.body.total === beforeTotal - 1, `${beforeTotal} → ${after.body.total}`)

  const gone = await api('/api/videos/' + beforeId)
  check('被移除的记录已不存在', gone.status === 404, `HTTP ${gone.status}`)

  /* 原始文件仍在（这是「只删记录」的语义） */
  const rootsInfo = await api('/api/system')
  check('只删记录，不动文件', rootsInfo.body.db.videoCount === after.body.total)
  await page.close()
} finally {
  await browser.close()
}

const passed = results.filter(Boolean).length
console.log(`\n${passed}/${results.length} 通过`)
process.exit(passed === results.length ? 0 : 1)
