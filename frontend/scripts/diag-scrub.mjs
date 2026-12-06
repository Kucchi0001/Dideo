/**
 * 拖动体验诊断：模拟真实手势，测量卡顿、卡死、边界行为。
 *
 * 用法：node scripts/diag-scrub.mjs [baseUrl]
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

async function open() {
  const page = await browser.newPage()
  await page.setViewport({ width: 1440, height: 900, deviceScaleFactor: 1 })
  await page.goto(BASE + '/', { waitUntil: 'networkidle0', timeout: 30000 })
  await new Promise((r) => setTimeout(r, 2200))
  return page
}

/* 把 slider 的操作封装成页面内函数 */
const HELPERS = `
  window.__sl = {
    el: () => document.querySelector('.slider'),
    active: () => document.querySelector('.video-slot[data-active] video'),
    pos(ratio) {
      const r = this.el().getBoundingClientRect();
      return { x: r.left + r.width * ratio, y: r.top + r.height / 2, r };
    },
    fire(type, ratio) {
      const p = this.pos(ratio);
      this.el().dispatchEvent(new PointerEvent(type, {
        bubbles: true, cancelable: true, pointerId: 1, pointerType: 'mouse',
        clientX: p.x, clientY: p.y
      }));
    }
  };
`

const page = await open()

console.log('══ 场景 1：快速连续拖动（模拟真实手指速度，60 次 move）══')
const fast = await page.evaluate(async (helpers) => {
  eval(helpers)
  const sl = window.__sl
  const v = () => sl.active()
  const wait = (ms) => new Promise((r) => setTimeout(r, ms))

  v().pause()
  v().currentTime = 0
  await wait(300)

  const t0 = performance.now()
  sl.fire('pointerdown', 0.05)
  await wait(30)

  /* 20ms 一次，从 5% 拖到 90%，模拟 1 秒的拖动 */
  const seeks = []
  for (let i = 1; i <= 60; i += 1) {
    const ratio = 0.05 + (0.85 * i) / 60
    const before = v().currentTime
    sl.fire('pointermove', ratio)
    await wait(16)
    seeks.push({ ratio, t: v().currentTime, expected: ratio * v().duration, before })
  }

  const dragMs = performance.now() - t0
  const endRatio = 0.9
  sl.fire('pointerup', endRatio)
  await wait(400)

  const settled = v().currentTime / v().duration
  const lag = Math.abs(settled - endRatio)

  /* 拖动中画面落后手指多少（以秒计） */
  const maxLag = Math.max(
    ...seeks.map((s) => Math.abs(s.t - s.expected)),
  )
  const avgLag =
    seeks.reduce((sum, s) => sum + Math.abs(s.t - s.expected), 0) / seeks.length

  return {
    dragMs,
    maxLag,
    avgLag,
    settled,
    lagAfterRelease: lag,
    paused: v().paused,
    readyState: v().readyState,
  }
}, HELPERS)

console.log(`  拖动总耗时          ${fast.dragMs.toFixed(0)}ms (60 次 move)`)
console.log(`  拖动中平均落后      ${(fast.avgLag * 1000).toFixed(0)}ms`)
console.log(`  拖动中最大落后      ${(fast.maxLag * 1000).toFixed(0)}ms`)
console.log(`  松手后落点误差      ${(fast.lagAfterRelease * 100).toFixed(2)}%`)
console.log(`  松手后是否恢复播放  ${!fast.paused}`)
console.log(`  readyState          ${fast.readyState}`)

console.log('\n══ 场景 2：拖到最右端（100%）══')
const atEnd = await page.evaluate(async (helpers) => {
  eval(helpers)
  const sl = window.__sl
  const v = () => sl.active()
  const wait = (ms) => new Promise((r) => setTimeout(r, ms))

  const titleBefore = document.querySelector('.stage-overlay-title')?.textContent
  sl.fire('pointerdown', 0.5)
  await wait(80)
  sl.fire('pointermove', 1)
  await wait(200)
  sl.fire('pointerup', 1)
  await wait(1500)

  const cur = v()
  return {
    titleBefore,
    titleAfter: document.querySelector('.stage-overlay-title')?.textContent,
    currentTime: cur?.currentTime,
    duration: cur?.duration,
    atVeryEnd: cur ? Math.abs(cur.duration - cur.currentTime) < 0.15 : null,
    paused: cur?.paused,
    ended: cur?.ended,
    playingState: document.querySelector('[aria-label="暂停"]') !== null,
  }
}, HELPERS)

console.log(`  视频标题            ${atEnd.titleBefore} → ${atEnd.titleAfter}`)
console.log(`  是否切走了视频      ${atEnd.titleBefore !== atEnd.titleAfter}`)
console.log(`  位置                ${atEnd.currentTime?.toFixed(2)} / ${atEnd.duration?.toFixed(2)}`)
console.log(`  停在末尾            ${atEnd.atVeryEnd}`)
console.log(`  已结束(ended)       ${atEnd.ended}`)
console.log(`  paused              ${atEnd.paused}`)

console.log('\n══ 场景 3：拖到最左端（0%）══')
const atStart = await page.evaluate(async (helpers) => {
  eval(helpers)
  const sl = window.__sl
  const v = () => sl.active()
  const wait = (ms) => new Promise((r) => setTimeout(r, ms))

  sl.fire('pointerdown', 0.5)
  await wait(80)
  sl.fire('pointermove', 0)
  await wait(200)
  sl.fire('pointerup', 0)
  await wait(600)

  const cur = v()
  return {
    currentTime: cur?.currentTime,
    paused: cur?.paused,
    title: document.querySelector('.stage-overlay-title')?.textContent,
  }
}, HELPERS)

console.log(`  位置                ${atStart.currentTime?.toFixed(2)}s`)
console.log(`  paused              ${atStart.paused}`)
console.log(`  标题                ${atStart.title}`)

console.log('\n══ 场景 4：拖动中途松开在滑块外 ══')
const outside = await page.evaluate(async (helpers) => {
  eval(helpers)
  const sl = window.__sl
  const v = () => sl.active()
  const wait = (ms) => new Promise((r) => setTimeout(r, ms))

  sl.fire('pointerdown', 0.4)
  await wait(100)
  sl.fire('pointermove', 0.7)
  await wait(100)

  /* 松手位置远离滑块 */
  const r = sl.el().getBoundingClientRect()
  sl.el().dispatchEvent(
    new PointerEvent('pointerup', {
      bubbles: true,
      cancelable: true,
      pointerId: 1,
      pointerType: 'mouse',
      clientX: r.left + r.width * 0.7,
      clientY: r.top + 300, // 远在下方
    }),
  )
  await wait(500)

  const cur = v()
  return {
    currentTime: cur?.currentTime,
    duration: cur?.duration,
    ratio: cur ? cur.currentTime / cur.duration : null,
    paused: cur?.paused,
    scrubbing: sl.el().getAttribute('data-scrubbing'),
  }
}, HELPERS)

console.log(`  落点                ${(outside.ratio * 100)?.toFixed(1)}%`)
console.log(`  paused              ${outside.paused}`)
console.log(`  残留 scrubbing 标记  ${outside.scrubbing}`)

console.log('\n══ 场景 5：连续两次快速拖动 ══')
const twice = await page.evaluate(async (helpers) => {
  eval(helpers)
  const sl = window.__sl
  const v = () => sl.active()
  const wait = (ms) => new Promise((r) => setTimeout(r, ms))

  sl.fire('pointerdown', 0.2)
  await wait(80)
  sl.fire('pointermove', 0.4)
  await wait(80)
  sl.fire('pointerup', 0.4)
  await wait(120) // 只隔 120ms 就再来一次

  sl.fire('pointerdown', 0.6)
  await wait(80)
  sl.fire('pointermove', 0.3)
  await wait(80)
  sl.fire('pointerup', 0.3)
  await wait(600)

  const cur = v()
  return {
    ratio: cur ? cur.currentTime / cur.duration : null,
    paused: cur?.paused,
    scrubbing: sl.el().getAttribute('data-scrubbing'),
    playingBtn: Boolean(document.querySelector('[aria-label="暂停"]')),
  }
}, HELPERS)

console.log(`  最终位置            ${(twice.ratio * 100)?.toFixed(1)}% (期望 30%)`)
console.log(`  paused              ${twice.paused}`)
console.log(`  残留 scrubbing 标记  ${twice.scrubbing}`)
console.log(`  界面显示「暂停」     ${twice.playingBtn} (即正在播放)`)

console.log('\n══ 场景 6：视频播完之后再拖动（ended → seek）══')
const afterEnded = await page.evaluate(async (helpers) => {
  eval(helpers)
  const sl = window.__sl
  const v = () => sl.active()
  const wait = (ms) => new Promise((r) => setTimeout(r, ms))

  /* 强制播到真正的 ended 状态 */
  v().currentTime = v().duration
  await v().play().catch(() => {})
  await wait(1000)
  const wasEnded = v().ended

  /* 在 ended 状态下拖回中点 */
  sl.fire('pointerdown', 0.5)
  await wait(150)
  const duringTime = v().currentTime
  sl.fire('pointerup', 0.5)
  await wait(600)

  const cur = v()
  return {
    wasEnded,
    duringTime,
    afterRatio: cur ? cur.currentTime / cur.duration : null,
    afterEnded: cur?.ended,
    paused: cur?.paused,
    scrubbing: sl.el().getAttribute('data-scrubbing'),
  }
}, HELPERS)

console.log(`  拖动前是否已结束    ${afterEnded.wasEnded}`)
console.log(`  拖动中位置          ${afterEnded.duringTime?.toFixed(2)}s`)
console.log(`  松手后落点          ${(afterEnded.afterRatio * 100)?.toFixed(1)}%`)
console.log(`  仍处于 ended        ${afterEnded.afterEnded}`)
console.log(`  paused              ${afterEnded.paused}`)
console.log(`  残留 scrubbing 标记  ${afterEnded.scrubbing}`)

await page.close()
await browser.close()
