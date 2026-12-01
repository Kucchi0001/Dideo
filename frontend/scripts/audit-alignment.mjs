/**
 * 视觉对齐审计 v2：直接输出关键元素的实测矩形，人工判断对齐关系。
 *
 * 用法：node scripts/audit-alignment.mjs [baseUrl]
 */
import puppeteer from 'puppeteer-core'

const CHROME =
  process.env.CHROME_PATH ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
const BASE = process.argv[2] ?? 'http://127.0.0.1:2400'

const browser = await puppeteer.launch({
  executablePath: CHROME,
  headless: true,
  args: ['--hide-scrollbars', '--no-first-run', '--autoplay-policy=no-user-gesture-required', '--mute-audio'],
})

async function open(path, width = 1440, height = 900) {
  const page = await browser.newPage()
  await page.setViewport({ width, height, deviceScaleFactor: 1 })
  await page.goto(BASE + path, { waitUntil: 'networkidle0', timeout: 30000 })
  await new Promise((r) => setTimeout(r, 1600))
  return page
}

const pad = (s, n) => String(s).padEnd(n)
const num = (v) => (v == null ? '—' : v.toFixed(1))

function table(title, rows) {
  console.log(`\n${title}`)
  console.log(`  ${pad('元素', 26)}${pad('left', 9)}${pad('right', 9)}${pad('top', 9)}${pad('bottom', 9)}${pad('h', 8)}w`)
  for (const r of rows) {
    if (!r.rect) {
      console.log(`  ${pad(r.name, 26)}(未找到)`)
      continue
    }
    const { l, r: rt, t, b, w } = r.rect
    console.log(
      `  ${pad(r.name, 26)}${pad(num(l), 9)}${pad(num(rt), 9)}${pad(num(t), 9)}${pad(num(b), 9)}${pad(num(b - t), 8)}${num(w)}`,
    )
  }
}

/* ── 仓库页 ── */
{
  const page = await open('/library')
  const data = await page.evaluate(() => {
    const pick = (sel, name, index = 0) => {
      const el = document.querySelectorAll(sel)[index]
      if (!el) return { name, rect: null }
      const b = el.getBoundingClientRect()
      return { name, rect: { l: b.left, r: b.right, t: b.top, b: b.bottom, w: b.width } }
    }
    const pickEl = (el, name) => {
      if (!el) return { name, rect: null }
      const b = el.getBoundingClientRect()
      return { name, rect: { l: b.left, r: b.right, t: b.top, b: b.bottom, w: b.width } }
    }
    const head = document.querySelector('.page-head')
    const buttons = head ? [...head.querySelectorAll('button')] : []
    const cards = [...document.querySelectorAll('.video-grid > *')]
    const firstRow = cards.filter(
      (c) => Math.abs(c.getBoundingClientRect().top - cards[0]?.getBoundingClientRect().top) < 2,
    )

    return {
      rows: [
        pick('.nav-shell', 'nav-shell'),
        pick('.page-head', 'page-head (含 padding)'),
        pick('.page-title', 'page-title 视频仓库'),
        pick('.page-count', 'page-count 25/25'),
        pick('.page-head input', 'search input'),
        pickEl(buttons[buttons.length - 1], 'sort button'),
        pick('.filter-row', 'filter-row (含 padding)'),
        pick('.filter-row .chip', 'first chip 全部'),
        pick('.video-grid', 'video-grid'),
        pick('.video-grid > *', 'card #1 (wrapper)'),
        pick('.video-card', 'card #1 (media)'),
        pick('.video-card-title', 'card #1 标题'),
        pick('.video-card-meta', 'card #1 元数据'),
        pickEl(firstRow[firstRow.length - 1], '首行末卡 wrapper'),
      ],
    }
  })
  table('=== 仓库页 1440×900 ===', data.rows)
  await page.close()
}

/* ── 播放页 ── */
{
  const page = await open('/')
  const data = await page.evaluate(() => {
    const pick = (sel, name) => {
      const el = document.querySelector(sel)
      if (!el) return { name, rect: null }
      const b = el.getBoundingClientRect()
      return { name, rect: { l: b.left, r: b.right, t: b.top, b: b.bottom, w: b.width } }
    }
    const overlay = document.querySelector('.stage-overlay')
    const btns = overlay ? [...overlay.querySelectorAll('button')] : []
    const r = (el) => {
      if (!el) return null
      const b = el.getBoundingClientRect()
      return { l: b.left, r: b.right, t: b.top, b: b.bottom, w: b.width }
    }
    return {
      rows: [
        pick('.nav-shell', 'nav-shell'),
        pick('.stage', 'stage'),
        pick('.stage-overlay', 'stage-overlay'),
        pick('.stage-overlay-index', 'index 01/8'),
        pick('.stage-overlay-title', 'title'),
        pick('.stage-overlay-meta', 'meta'),
        pick('.stage-overlay .slider', 'progress'),
        { name: 'first button', rect: r(btns[0]) },
        { name: 'last button', rect: r(btns[btns.length - 1]) },
      ],
    }
  })
  table('=== 播放页 1440×900 ===', data.rows)
  await page.close()
}

/* ── 设置页 ── */
{
  const page = await open('/settings')
  const data = await page.evaluate(() => {
    const pick = (sel, name) => {
      const el = document.querySelector(sel)
      if (!el) return { name, rect: null }
      const b = el.getBoundingClientRect()
      return { name, rect: { l: b.left, r: b.right, t: b.top, b: b.bottom, w: b.width } }
    }
    const section = document.querySelector('.settings-layout section')
    const panel = section?.querySelector(':scope > div:last-child')
    const rowLabel = panel?.querySelector('span') // 第一行 label
    const rowValue = panel?.querySelectorAll('span')[panel.querySelectorAll('span').length - 1]
    return {
      rows: [
        pick('.nav-shell', 'nav-shell'),
        pick('.settings-layout aside', 'aside 锚点导航'),
        pick('.settings-layout .page-title', 'page-title 设置'),
        pick('.settings-layout section', 'section 媒体'),
        { name: 'group icon', rect: (() => {
          const el = section?.querySelector('span svg')
          if (!el) return null
          const b = el.getBoundingClientRect()
          return { l: b.left, r: b.right, t: b.top, b: b.bottom, w: b.width }
        })() },
        pick('.settings-layout section h2', 'group title 媒体'),
        panel
          ? { name: 'panel 卡片', rect: (() => {
              const b = panel.getBoundingClientRect()
              return { l: b.left, r: b.right, t: b.top, b: b.bottom, w: b.width }
            })() }
          : { name: 'panel 卡片', rect: null },
      ],
    }
  })
  table('=== 设置页 1440×900 ===', data.rows)
  await page.close()
}

await browser.close()
