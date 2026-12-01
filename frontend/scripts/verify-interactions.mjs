/**
 * 交互冒烟：确认每个可见控件点下去真的有反应。
 * 用法：node scripts/verify-interactions.mjs [baseUrl]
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

const browser = await puppeteer.launch({
  executablePath: CHROME,
  headless: true,
  args: ['--hide-scrollbars', '--no-first-run', '--autoplay-policy=no-user-gesture-required', '--mute-audio'],
})

async function open(path, width = 1440, height = 900) {
  const page = await browser.newPage()
  await page.setViewport({ width, height, deviceScaleFactor: 1 })
  await page.goto(BASE + path, { waitUntil: 'networkidle0', timeout: 30000 })
  await new Promise((r) => setTimeout(r, 2000))
  return page
}

try {
  /* ── 1. 设置页侧边导航真的能滚 ───────────────────── */
  let page = await open('/settings')
  const navButtons = await page.$$('aside button')
  check('侧边导航渲染为可点击按钮', navButtons.length === 5, `${navButtons.length} 个`)

  const beforeY = await page.evaluate(() => window.scrollY)
  await page.evaluate(() => {
    const buttons = [...document.querySelectorAll('aside button')]
    buttons[3]?.click() // 数据
  })
  await new Promise((r) => setTimeout(r, 1200))
  const afterY = await page.evaluate(() => window.scrollY)
  check('点击「数据」页面滚动', afterY > beforeY, `${beforeY} → ${afterY}`)

  const activeLabel = await page.evaluate(() => {
    const active = document.querySelector('aside button[aria-current="true"]')
    return active ? active.textContent?.trim() : null
  })
  check('高亮跟随到被点的分组', activeLabel === '数据', `active=${activeLabel}`)

  /* 滚回顶部，确认高亮会回到「媒体」 */
  await page.evaluate(() => window.scrollTo(0, 0))
  await new Promise((r) => setTimeout(r, 1200))
  const topActive = await page.evaluate(() => {
    const active = document.querySelector('aside button[aria-current="true"]')
    return active ? active.textContent?.trim() : null
  })
  check('滚回顶部高亮回到「媒体」', topActive === '媒体', `active=${topActive}`)
  await page.close()

  /* ── 2. 仓库页卡片点击能进播放页 ─────────────────── */
  page = await open('/library')
  const firstTitle = await page.evaluate(
    () => document.querySelector('.video-card-title')?.textContent?.trim() ?? '',
  )
  await page.click('.video-card')
  await new Promise((r) => setTimeout(r, 2600))
  const afterClick = await page.evaluate(() => ({
    url: location.pathname + location.search,
    title: document.querySelector('.stage-overlay-title')?.textContent?.trim() ?? '',
    hasVideo: !!document.querySelector('video'),
  }))
  check('点卡片跳转到播放页并带上 ?v=', /\/\?v=\d+/.test(afterClick.url), afterClick.url)
  check(
    '播放页显示的是被点的那一条',
    afterClick.title === firstTitle && afterClick.title !== '',
    `clicked=${firstTitle} shown=${afterClick.title}`,
  )
  check('播放页有 video 元素', afterClick.hasVideo)
  await page.close()

  /* ── 2.5 单击舞台切换播放 ────────────────────────── */
  page = await open('/')
  const clickToggle = await page.evaluate(async () => {
    const stage = document.querySelector('.stage')
    const vids = () => [...document.querySelectorAll('video')]
    const playingNow = () => vids().some((v) => !v.paused)

    // 把播放位置拉回开头：测试素材很短，跑到这里可能已经播完，
    // 播完状态下 play() 会立刻再次 ended，看起来像"点击无效"。
    const rewind = () => {
      for (const v of vids()) {
        if (v.duration && Number.isFinite(v.duration) && v.currentTime > v.duration - 0.5) {
          v.currentTime = 0
        }
      }
    }
    rewind()
    await new Promise((r) => setTimeout(r, 150))

    const before = playingNow()
    stage?.dispatchEvent(new MouseEvent('click', { bubbles: true, clientX: 700, clientY: 300 }))
    await new Promise((r) => setTimeout(r, 700))
    const afterFirst = playingNow()
    rewind()
    stage?.dispatchEvent(new MouseEvent('click', { bubbles: true, clientX: 700, clientY: 300 }))
    await new Promise((r) => setTimeout(r, 700))
    const afterSecond = playingNow()
    return { before, afterFirst, afterSecond }
  })
  // 不假设"进入页面时正在播放"：测试素材很短，加载完可能已经播完。
  // 断言的是「点击让状态翻转」，这才是这个交互的定义。
  check(
    '单击舞台切换播放状态',
    clickToggle.before !== clickToggle.afterFirst,
    JSON.stringify(clickToggle),
  )
  check(
    '再单击切回原状态',
    clickToggle.afterFirst !== clickToggle.afterSecond,
    JSON.stringify(clickToggle),
  )
  await page.close()

  /* ── 3. 播放页控制条可用 ─────────────────────────── */
  page = await open('/')
  const playState = await page.evaluate(async () => {
    const btn = [...document.querySelectorAll('.stage button')].find(
      (b) => b.getAttribute('aria-label') === '暂停' || b.getAttribute('aria-label') === '播放',
    )
    const before = [...document.querySelectorAll('video')].some((v) => !v.paused)
    btn?.click()
    await new Promise((r) => setTimeout(r, 600))
    const after = [...document.querySelectorAll('video')].some((v) => !v.paused)
    return { before, after, label: btn?.getAttribute('aria-label') }
  })
  check('播放/暂停按钮改变实际播放状态', playState.before !== playState.after, JSON.stringify(playState))

  const advanced = await page.evaluate(async () => {
    const before = document.querySelector('.stage-overlay-title')?.textContent?.trim()
    const btn = [...document.querySelectorAll('.stage button')].find(
      (b) => b.getAttribute('aria-label') === '下一条',
    )
    btn?.click()
    await new Promise((r) => setTimeout(r, 2200))
    const after = document.querySelector('.stage-overlay-title')?.textContent?.trim()
    return { before, after }
  })
  check('「下一条」切换视频', advanced.before !== advanced.after, `${advanced.before} → ${advanced.after}`)
  await page.close()
} finally {
  await browser.close()
}

const passed = results.filter(Boolean).length
console.log(`\n${passed}/${results.length} 通过`)
process.exit(passed === results.length ? 0 : 1)
