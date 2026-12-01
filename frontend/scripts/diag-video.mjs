/**
 * 诊断 <video> 的真实状态：src、readyState、error.code、networkState。
 * 用法：node scripts/diag-video.mjs
 */
import puppeteer from 'puppeteer-core'

const CHROME =
  process.env.CHROME_PATH ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
const BASE = process.argv[2] ?? 'http://127.0.0.1:5273'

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

const page = await browser.newPage()
await page.setViewport({ width: 1440, height: 900 })

const logs = []
page.on('console', (msg) => logs.push(`[${msg.type()}] ${msg.text()}`))
page.on('pageerror', (err) => logs.push(`[pageerror] ${err.message}`))
page.on('requestfailed', (req) =>
  logs.push(`[reqfail] ${req.url()} :: ${req.failure()?.errorText}`),
)

await page.goto(BASE + '/', { waitUntil: 'networkidle0', timeout: 30000 })
await new Promise((r) => setTimeout(r, 3500))

const info = await page.evaluate(() => {
  const videos = [...document.querySelectorAll('video')]
  return {
    canPlayH264: document.createElement('video').canPlayType('video/mp4; codecs="avc1.42E01E"'),
    canPlayWebm: document.createElement('video').canPlayType('video/webm; codecs="vp9"'),
    videos: videos.map((v) => ({
      src: v.currentSrc || v.src,
      paused: v.paused,
      muted: v.muted,
      readyState: v.readyState,
      networkState: v.networkState,
      errorCode: v.error?.code ?? null,
      errorMessage: v.error?.message ?? null,
      duration: Number.isFinite(v.duration) ? Math.round(v.duration * 10) / 10 : null,
      currentTime: Math.round(v.currentTime * 10) / 10,
      videoWidth: v.videoWidth,
      videoHeight: v.videoHeight,
    })),
  }
})

console.log(JSON.stringify(info, null, 2))
if (logs.length) {
  console.log('\n--- console / network ---')
  logs.slice(-25).forEach((l) => console.log(l))
}

await browser.close()
