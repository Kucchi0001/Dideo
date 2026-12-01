/**
 * 响应式回归截图（docs/06-layout.md §11 的 14 个断点里最关键的几档）。
 * 用法：node scripts/shoot.mjs [baseUrl]
 * 依赖本机 Chrome；视口由 CDP 精确设置，不受 Chrome 最小窗口宽度限制。
 */
import puppeteer from 'puppeteer-core'
import { mkdirSync } from 'node:fs'
import { resolve, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url))
const OUT = resolve(HERE, '..', '..', '.shots')
const BASE = process.argv[2] ?? 'http://127.0.0.1:5273'

const CHROME =
  process.env.CHROME_PATH ??
  'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'

const CASES = [
  { name: 't0-stream', w: 390, h: 844, path: '/', mobile: true },
  { name: 't0-library', w: 390, h: 844, path: '/library', mobile: true },
  { name: 't0-settings', w: 390, h: 844, path: '/settings', mobile: true },
  { name: 't1-stream', w: 844, h: 390, path: '/', mobile: true },
  { name: 't2-stream', w: 768, h: 1024, path: '/', mobile: false },
  { name: 't2-library', w: 768, h: 1024, path: '/library', mobile: false },
  { name: 't3-stream', w: 1280, h: 800, path: '/', mobile: false },
  { name: 't4-stream', w: 1440, h: 900, path: '/', mobile: false },
  { name: 't4-library', w: 1440, h: 900, path: '/library', mobile: false },
  { name: 't4-settings', w: 1440, h: 900, path: '/settings', mobile: false },
  { name: 't5-settings', w: 2560, h: 1440, path: '/settings', mobile: false },
  { name: 'uw-settings', w: 3440, h: 1440, path: '/settings', mobile: false },
  { name: 't5-stream', w: 1920, h: 1080, path: '/', mobile: false },
  { name: 't5-library', w: 1920, h: 1080, path: '/library', mobile: false },
  { name: 'uw-stream', w: 3440, h: 1440, path: '/', mobile: false },
]

mkdirSync(OUT, { recursive: true })

const browser = await puppeteer.launch({
  executablePath: CHROME,
  headless: true,
  args: [
    '--hide-scrollbars',
    '--disable-gpu',
    '--no-first-run',
    '--autoplay-policy=no-user-gesture-required',
    '--mute-audio',
  ],
})

for (const c of CASES) {
  const page = await browser.newPage()
  await page.setViewport({
    width: c.w,
    height: c.h,
    deviceScaleFactor: 1,
    isMobile: c.mobile,
    hasTouch: c.mobile,
  })
  await page.goto(BASE + c.path, { waitUntil: 'networkidle0', timeout: 30000 })
  await new Promise((r) => setTimeout(r, 2200))

  // 记录真实视口与档位，防止"以为在测 T0 其实在测 T2"
  const info = await page.evaluate(() => {
    const shell = document.querySelector('.app-shell')
    const tab = document.querySelector('.tab-bar')
    return {
      vw: window.innerWidth,
      vh: window.innerHeight,
      tier: shell?.getAttribute('data-tier') ?? '?',
      tabWidth: tab ? Math.round(tab.getBoundingClientRect().width) : null,
      docWidth: document.documentElement.scrollWidth,
    }
  })

  await page.screenshot({ path: `${OUT}/${c.name}.png` })
  console.log(
    `${c.name.padEnd(14)} ${String(c.w)}x${c.h}  vw=${info.vw} tier=T${info.tier}  tabW=${info.tabWidth ?? '-'}  docW=${info.docWidth}`,
  )
  await page.close()
}

await browser.close()
console.log('done ->', OUT)
