/**
 * 进度条拖动的专项验证：逐帧精度、实时跟手、无回弹、时间提示。
 *
 * 用法：node scripts/verify-scrub.mjs [baseUrl]
 */
import puppeteer from 'puppeteer-core'

const CHROME =
  process.env.CHROME_PATH ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
const BASE = process.argv[2] ?? 'http://127.0.0.1:2400'

const results = []
const check = (label, ok, detail = '') => {
  results.push(ok)
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${label}${detail ? `  (${detail})` : ''}`)
}

const browser = await puppeteer.launch({
  executablePath: CHROME,
  headless: true,
  args: ['--hide-scrollbars', '--no-first-run', '--autoplay-policy=no-user-gesture-required', '--mute-audio'],
})

async function open(path = '/', touch = false) {
  const page = await browser.newPage()
  await page.setViewport({
    width: 1440,
    height: 900,
    deviceScaleFactor: 1,
    isMobile: touch,
    hasTouch: touch,
  })
  await page.goto(BASE + path, { waitUntil: 'networkidle0', timeout: 30000 })
  await new Promise((r) => setTimeout(r, 2200))
  return page
}

try {
  const page = await open('/')

  /* ── 拖动过程中：视频真实跳转 + 时间提示 ── */
  const live = await page.evaluate(async () => {
    const slider = document.querySelector('.slider')
    const rect = slider.getBoundingClientRect()
    const active = () => document.querySelector('.video-slot[data-active] video')

    const at = (ratio) => ({
      x: rect.left + rect.width * ratio,
      y: rect.top + rect.height / 2,
    })
    const fire = (type, ratio) => {
      const p = at(ratio)
      slider.dispatchEvent(
        new PointerEvent(type, {
          bubbles: true,
          cancelable: true,
          pointerId: 1,
          pointerType: 'mouse',
          clientX: p.x,
          clientY: p.y,
        }),
      )
    }
    const wait = (ms) => new Promise((r) => setTimeout(r, ms))

    const v0 = active()
    const total = v0?.duration ?? 0
    const pausedBefore = v0?.paused

    fire('pointerdown', 0.1)
    await wait(180)

    /* 拖动过程中必须暂停 */
    const pausedDuring = active()?.paused

    /* 拖到 60%，视频真实位置应该跟着走 */
    fire('pointermove', 0.6)
    await wait(220)
    const midTime = active()?.currentTime ?? 0
    const midRatio = total ? midTime / total : 0

    /* 时间提示气泡是否出现，内容是否与位置一致 */
    const bubble = document.querySelector('.slider-time')
    const bubbleText = bubble?.textContent?.trim() ?? ''
    const bubbleShown = Boolean(bubble)

    /* 再拖到 85%，确认继续跟手 */
    fire('pointermove', 0.85)
    await wait(220)
    const lateTime = active()?.currentTime ?? 0
    const lateRatio = total ? lateTime / total : 0

    const bubbleText2 = document.querySelector('.slider-time')?.textContent?.trim() ?? ''

    /* 松手：记录松手瞬间的 UI 百分比，之后连续采样看是否回弹 */
    const fill = slider.querySelector('.slider-fill')
    fire('pointerup', 0.85)

    const samples = []
    for (let i = 0; i < 8; i += 1) {
      await wait(60)
      samples.push(parseFloat(fill.style.width))
    }

    /* 松手瞬间立刻采样：之后视频会继续播放，位置自然会往前走，
       那不是定位误差。 */
    const landedTime = active()?.currentTime ?? 0
    const landedRatio = total ? landedTime / total : 0

    // 松手 120ms 后就该恢复播放；再往后素材可能已经播完，paused 会变 true，
    // 那是"播完了"而不是"没恢复"。
    await wait(120)
    const resumedPaused = active()?.paused
    await wait(300)
    const resumedRatio = total ? (active()?.currentTime ?? 0) / total : 0

    return {
      total,
      pausedBefore,
      pausedDuring,
      midRatio,
      lateRatio,
      landedRatio,
      resumedRatio,
      bubbleShown,
      bubbleText,
      bubbleText2,
      samples,
      resumedPaused,
    }
  })

  check('拖动开始后视频暂停', live.pausedDuring === true, `paused=${live.pausedDuring}`)

  check(
    '拖动到 60% 时画面已跳到该处',
    Math.abs(live.midRatio - 0.6) < 0.08,
    `实际 ${(live.midRatio * 100).toFixed(1)}%`,
  )

  check(
    '继续拖到 85% 仍跟手',
    Math.abs(live.lateRatio - 0.85) < 0.08,
    `实际 ${(live.lateRatio * 100).toFixed(1)}%`,
  )

  check('拖动时出现时间提示', live.bubbleShown === true, live.bubbleText)

  check(
    '时间提示精确到百分之一秒',
    /^\d+:\d{2}\.\d{2}$/.test(live.bubbleText),
    `"${live.bubbleText}"`,
  )

  check(
    '位置变化时时间提示同步变化',
    live.bubbleText !== live.bubbleText2,
    `"${live.bubbleText}" → "${live.bubbleText2}"`,
  )

  /* 回弹检测：松手后 UI 不应出现明显回落再回来 */
  const minSample = Math.min(...live.samples)
  const maxSample = Math.max(...live.samples)
  check(
    '松手后没有回弹',
    minSample > 70,
    `采样区间 ${minSample.toFixed(1)}% ~ ${maxSample.toFixed(1)}%`,
  )

  check(
    '松手瞬间落在 85% 附近',
    Math.abs(live.landedRatio - 0.85) < 0.08,
    `实际 ${(live.landedRatio * 100).toFixed(1)}%`,
  )
  // 松手后的位置要么继续前进，要么视频已播完并自动切到下一条（位置归零）。
  // 两种都说明"恢复了播放"，写死"必须变大"会在素材较短时误报。
  const advanced = live.resumedRatio > live.landedRatio
  const switched = live.resumedRatio < 0.15 && live.landedRatio > 0.5
  check(
    '松手后继续播放（前进或已切下一条）',
    advanced || switched,
    `${(live.landedRatio * 100).toFixed(1)}% → ${(live.resumedRatio * 100).toFixed(1)}%` +
      (switched ? ' 已切下一条' : ''),
  )

  check('松手后恢复播放', live.resumedPaused === false, `paused=${live.resumedPaused}`)

  /* ── 逐帧精度：相邻两次 1px 的拖动应产生不同的时间 ── */
  const precision = await page.evaluate(async () => {
    const slider = document.querySelector('.slider')
    const rect = slider.getBoundingClientRect()
    const active = () => document.querySelector('.video-slot[data-active] video')
    const wait = (ms) => new Promise((r) => setTimeout(r, ms))

    /* 复位：上一段测试可能把视频留在了末尾（ended），
       ended 状态下的 seek 行为与播放中不同，会污染这项测量。 */
    const a = active()
    if (a) {
      a.currentTime = a.duration * 0.4
      a.pause()
    }
    await wait(400)

    const fire = (type, clientX) => {
      slider.dispatchEvent(
        new PointerEvent(type, {
          bubbles: true,
          cancelable: true,
          pointerId: 1,
          pointerType: 'mouse',
          clientX,
          clientY: rect.top + rect.height / 2,
        }),
      )
    }

    // 真正的 1 CSS 像素（之前误把"1%"当成了 1px）
    const pxStep = 1
    const base = rect.left + rect.width * 0.5

    fire('pointerdown', base)
    await wait(150)

    const times = []
    for (const dx of [0, 1, 2, 3]) {
      fire('pointermove', base + dx * pxStep)
      await wait(160)
      times.push(active()?.currentTime ?? 0)
    }
    fire('pointerup', base + 3 * pxStep)
    await wait(300)

    /* 相邻样本之间的时间差 */
    const deltas = times.slice(1).map((t, i) => Math.abs(t - times[i]))
    return { times, deltas, frame: 1 / 24 }  // 24fps 下一帧的时长，不是总时长/24
  })

  const minDelta = Math.min(...precision.deltas)
  check(
    '拖动 1 像素就能产生可分辨的时间差',
    minDelta > 0.001,
    `最小步进 ${(minDelta * 1000).toFixed(1)}ms`,
  )

  check(
    '步进小于一帧（24fps 下 41.7ms）',
    minDelta < precision.frame,
    `${(minDelta * 1000).toFixed(1)}ms < ${(precision.frame * 1000).toFixed(1)}ms`,
  )

  await page.close()
} finally {
  await browser.close()
}

const passed = results.filter(Boolean).length
console.log(`\n${passed}/${results.length} 通过`)
process.exit(passed === results.length ? 0 : 1)
