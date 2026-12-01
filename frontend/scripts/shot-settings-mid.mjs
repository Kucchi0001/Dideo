/**
 * 截一张停在「数据」分组的设置页，用来肉眼确认选中态。
 * 用法：node scripts/shot-settings-mid.mjs [baseUrl]
 */
import puppeteer from 'puppeteer-core'
import { resolve, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url))
const OUT = resolve(HERE, '..', '..', '.shots', 'settings-scrolled.png')
const BASE = process.argv[2] ?? 'http://127.0.0.1:2400'
const CHROME =
  process.env.CHROME_PATH ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'

const browser = await puppeteer.launch({
  executablePath: CHROME,
  headless: true,
  args: ['--hide-scrollbars', '--no-first-run'],
})
const page = await browser.newPage()
await page.setViewport({ width: 1440, height: 900, deviceScaleFactor: 1 })
await page.goto(BASE + '/settings', { waitUntil: 'networkidle0', timeout: 30000 })
await new Promise((r) => setTimeout(r, 1800))

await page.evaluate(() => {
  const buttons = [...document.querySelectorAll('aside button')]
  buttons[3]?.click()
})
await new Promise((r) => setTimeout(r, 1400))

const state = await page.evaluate(() => {
  const active = document.querySelector('aside button[aria-current="true"]')
  return {
    active: active?.textContent?.trim() ?? null,
    scrollY: Math.round(window.scrollY),
  }
})

await page.screenshot({ path: OUT })
console.log(`active=${state.active} scrollY=${state.scrollY} -> ${OUT}`)
await browser.close()
