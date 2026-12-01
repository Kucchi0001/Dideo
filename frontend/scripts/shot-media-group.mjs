/**
 * 截一张设置页媒体分组（含多目录列表），用于人工核对布局。
 */
import puppeteer from 'puppeteer-core'
import { resolve, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url))
const OUT = resolve(HERE, '..', '..', '.shots', 'settings-roots.png')
const BASE = process.argv[2] ?? 'http://127.0.0.1:2400'
const CHROME =
  process.env.CHROME_PATH ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'

const browser = await puppeteer.launch({
  executablePath: CHROME,
  headless: true,
  args: ['--hide-scrollbars', '--no-first-run'],
})
const page = await browser.newPage()
await page.setViewport({ width: 1440, height: 1000, deviceScaleFactor: 1 })
await page.goto(BASE + '/settings', { waitUntil: 'networkidle0', timeout: 30000 })
await new Promise((r) => setTimeout(r, 2000))

const el = await page.$('#settings-media')
if (el) {
  await el.screenshot({ path: OUT })
  console.log('saved', OUT)
} else {
  console.log('settings-media not found')
}
await browser.close()
