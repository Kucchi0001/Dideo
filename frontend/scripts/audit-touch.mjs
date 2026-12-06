/**
 * 触控目标审计。
 *
 * 在真实触控设备视口（hasTouch + isMobile 模拟）下测量所有可交互元素的
 * 命中区域，报告小于 44×44 CSS px 的项。
 *
 * 44 来自 Apple HIG；Material Design 用 48；WCAG 2.5.5 (AAA) 也是 44。
 * 取 44 作为下限。
 *
 * 用法：node scripts/audit-touch.mjs [baseUrl]
 */
import puppeteer from 'puppeteer-core'

const CHROME =
  process.env.CHROME_PATH ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
const BASE = process.argv[2] ?? 'http://127.0.0.1:2400'
const MIN = 44

const DEVICES = [
  { name: 'iPad 竖屏', w: 768, h: 1024 },
  { name: 'iPad 横屏', w: 1024, h: 768 },
  { name: 'iPad Pro 11 横屏', w: 1194, h: 834 },
  { name: 'iPad Pro 12.9 横屏', w: 1366, h: 1024 },
]

const browser = await puppeteer.launch({
  executablePath: CHROME,
  headless: true,
  args: ['--hide-scrollbars', '--no-first-run', '--autoplay-policy=no-user-gesture-required', '--mute-audio'],
})

/** 采集页面上所有可交互元素的实际命中尺寸 */
async function collect(page) {
  return page.evaluate(() => {
    const SEL = 'button, a[href], input, [role="button"], [tabindex]:not([tabindex="-1"])'
    const seen = new Set()
    const out = []
    for (const el of document.querySelectorAll(SEL)) {
      const r = el.getBoundingClientRect()
      if (r.width < 0.5 || r.height < 0.5) continue // 不可见
      const cs = getComputedStyle(el)
      if (cs.visibility === 'hidden' || cs.display === 'none' || Number(cs.opacity) === 0) continue
      // 取一个稳定标识
      const label =
        el.getAttribute('aria-label') ||
        el.getAttribute('title') ||
        (el.textContent ?? '').trim().slice(0, 18) ||
        el.className.split(' ').slice(0, 2).join('.')
      const key = label + '@' + Math.round(r.left) + ',' + Math.round(r.top)
      if (seen.has(key)) continue
      seen.add(key)
      out.push({
        label,
        tag: el.tagName.toLowerCase(),
        cls: el.className?.toString().split(' ').slice(0, 2).join('.') ?? '',
        w: Math.round(r.width * 10) / 10,
        h: Math.round(r.height * 10) / 10,
      })
    }
    return out
  })
}

/** 只统计"手指需要精准点中"的项：排除整宽的文字链接与卡片 */
function isTarget(item) {
  if (item.w >= 200 && item.h >= 44) return false // 大块，随便点
  return true
}

async function audit(path, label) {
  console.log(`\n══ ${label} (${path}) ══`)
  for (const dev of DEVICES) {
    const page = await browser.newPage()
    await page.setViewport({
      width: dev.w,
      height: dev.h,
      deviceScaleFactor: 2,
      isMobile: true,
      hasTouch: true,
    })
    await page.goto(BASE + path, { waitUntil: 'networkidle0', timeout: 30000 })
    await new Promise((r) => setTimeout(r, 1500))

    const coarse = await page.evaluate(() => matchMedia('(pointer: coarse)').matches)
    const items = (await collect(page)).filter(isTarget)
    const small = items.filter((i) => i.w < MIN || i.h < MIN)

    console.log(
      `\n  ${dev.name}  ${dev.w}×${dev.h}   pointer:coarse=${coarse}` +
        `   可交互 ${items.length} 个，不达标 ${small.length} 个`,
    )
    for (const s of small.slice(0, 12)) {
      const mark = s.w < MIN && s.h < MIN ? '两向都不足' : s.h < MIN ? '高度不足' : '宽度不足'
      console.log(`    ${String(s.w).padStart(5)}×${String(s.h).padEnd(5)}  ${mark.padEnd(6)}  ${s.label}`)
    }
    if (small.length > 12) console.log(`    … 另有 ${small.length - 12} 个`)

    await page.close()
  }
}

try {
  await audit('/', '播放页')
  await audit('/library', '仓库页')
  await audit('/settings', '设置页')
} finally {
  await browser.close()
}
