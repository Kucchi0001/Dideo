/**
 * 验证前端是否真的消费了设置项。
 * 直接改后端设置 → 重新加载页面 → 检查 DOM / <video> 的实际状态。
 *
 * 用法：node scripts/verify-prefs.mjs [baseUrl]
 */
import puppeteer from 'puppeteer-core'

const CHROME =
  process.env.CHROME_PATH ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
const BASE = process.argv[2] ?? 'http://127.0.0.1:2400'

const results = []
function check(label, ok, detail = '') {
  results.push(ok)
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${label}${detail ? `  (${detail})` : ''}`)
}

async function api(path, method = 'GET', body) {
  const res = await fetch(BASE + path, {
    method,
    headers: body ? { 'Content-Type': 'application/json' } : {},
    body: body ? JSON.stringify(body) : undefined,
  })
  if (!res.ok) throw new Error(`${method} ${path} -> ${res.status}`)
  const text = await res.text()
  return text ? JSON.parse(text) : null
}

const original = await api('/api/settings')

const browser = await puppeteer.launch({
  executablePath: CHROME,
  headless: true,
  args: [
    '--hide-scrollbars',
    '--no-first-run',
    '--autoplay-policy=no-user-gesture-required',
    '--mute-audio',
  ],
})

async function open(path, width = 1440, height = 900) {
  const page = await browser.newPage()
  await page.setViewport({ width, height, deviceScaleFactor: 1 })
  await page.goto(BASE + path, { waitUntil: 'networkidle0', timeout: 30000 })
  await new Promise((r) => setTimeout(r, 2200))
  return page
}

try {
  /* ── 1. 默认设置下的基线 ───────────────────────────── */
  let page = await open('/library')
  const baseline = await page.evaluate(() => ({
    meta: document.querySelectorAll('.video-card-meta').length,
    cards: document.querySelectorAll('.video-card').length,
    masonry: !!document.querySelector('.video-masonry'),
  }))
  check('基线：卡片显示文件名', baseline.meta > 0, `meta=${baseline.meta}`)
  check('基线：网格非瀑布流', !baseline.masonry)
  await page.close()

  /* ── 2. 改设置后重新加载 ───────────────────────────── */
  await api('/api/settings', 'PUT', {
    library: { showFilename: false, cardRatio: 'original' },
    playback: { mutedByDefault: false },
  })

  page = await open('/library')
  const changed = await page.evaluate(() => {
    const cards = [...document.querySelectorAll('.video-card')]
    return {
      meta: document.querySelectorAll('.video-card-meta').length,
      cards: cards.length,
      masonry: !!document.querySelector('.video-masonry'),
      originalRatio: cards.filter((c) => c.dataset.ratio === 'original').length,
      firstAspect: cards[0] ? getComputedStyle(cards[0]).aspectRatio : '',
    }
  })
  check('showFilename=false → 文件名行消失', changed.meta === 0, `meta=${changed.meta}`)
  check('cardRatio=original → 网格变瀑布流', changed.masonry)
  check(
    'cardRatio=original → 卡片标记为原始比例',
    changed.originalRatio === changed.cards && changed.cards > 0,
    `${changed.originalRatio}/${changed.cards}`,
  )
  check(
    '卡片比例不再是 3/4',
    changed.firstAspect !== '3 / 4' && changed.firstAspect !== '0.75',
    changed.firstAspect,
  )
  await page.close()

  /* ── 3. 播放页：mutedByDefault=false ───────────────── */
  page = await open('/')
  const audio = await page.evaluate(() => {
    const videos = [...document.querySelectorAll('video')]
    return { count: videos.length, muted: videos.map((v) => v.muted) }
  })
  check(
    'mutedByDefault=false → <video> 不是静音',
    audio.count > 0 && audio.muted.every((m) => m === false),
    `muted=${JSON.stringify(audio.muted)}`,
  )
  await page.close()

  /* ── 4. 改回 true，确认可逆 ────────────────────────── */
  await api('/api/settings', 'PUT', { playback: { mutedByDefault: true } })
  page = await open('/')
  const reMuted = await page.evaluate(() => {
    const v = document.querySelector('video')
    return v ? v.muted : null
  })
  check('改回 mutedByDefault=true → 恢复静音', reMuted === true, `muted=${reMuted}`)
  await page.close()
} finally {
  await api('/api/settings', 'PUT', {
    playback: original.playback,
    library: original.library,
  })
  await browser.close()
  console.log('\n已恢复原始设置')
}

const passed = results.filter(Boolean).length
console.log(`\n${passed}/${results.length} 通过`)
process.exit(passed === results.length ? 0 : 1)
