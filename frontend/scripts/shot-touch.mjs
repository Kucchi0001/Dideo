/**
 * 在触控设备视口下截图，用于人工核对触控布局。
 */
import puppeteer from 'puppeteer-core'
import { resolve, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url))
const SHOTS = resolve(HERE, '..', '..', '.shots')
const BASE = process.argv[2] ?? 'http://127.0.0.1:2400'
const CHROME =
  process.env.CHROME_PATH ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'

const CASES = [
  { name: 'ipad-landscape-stream', w: 1024, h: 768, path: '/' },
  { name: 'ipad-landscape-settings', w: 1024, h: 768, path: '/settings' },
  { name: 'ipad-portrait-library', w: 768, h: 1024, path: '/library' },
  { name: 'desktop-stream', w: 1440, h: 900, path: '/', touch: false },
]

const browser = await puppeteer.launch({
  executablePath: CHROME,
  headless: true,
  args: ['--hide-scrollbars', '--no-first-run', '--autoplay-policy=no-user-gesture-required', '--mute-audio'],
})

for (const c of CASES) {
  const page = await browser.newPage()
  const touch = c.touch !== false
  await page.setViewport({
    width: c.w,
    height: c.h,
    deviceScaleFactor: 1,
    isMobile: touch,
    hasTouch: touch,
  })
  await page.goto(BASE + c.path, { waitUntil: 'networkidle0', timeout: 30000 })
  await new Promise((r) => setTimeout(r, 2200))
  await page.screenshot({ path: resolve(SHOTS, c.name + '.png') })
  const coarse = await page.evaluate(() => matchMedia('(pointer: coarse)').matches)
  console.log(`${c.name.padEnd(28)} ${c.w}×${c.h}  pointer:coarse=${coarse}`)
  await page.close()
}

await browser.close()
