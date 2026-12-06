/**
 * 三个用户报告问题的回归验证。
 *
 * 1. 进度条必须能拖动（视觉跟随指针，松手跳转）
 * 2. 默认静音时，暂停再播放不能自动开声音
 * 3. （后端行为，见 verify_scan_purge.py）
 *
 * 用法：node scripts/verify-fixes.mjs [baseUrl]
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
  await new Promise((r) => setTimeout(r, 2000))
  return page
}

try {
  /* ── 1. 进度条拖动 ── */
  const page = await open('/')

  const drag = await page.evaluate(async () => {
    const slider = document.querySelector('.slider')
    if (!slider) return { ok: false, reason: 'no slider' }
    const rect = slider.getBoundingClientRect()

    /* 先记录拖动前的 fill 宽度 */
    const fill = slider.querySelector('.slider-fill')
    const before = fill ? parseFloat(fill.style.width) : 0

    const pt = (ratio) => ({
      clientX: rect.left + rect.width * ratio,
      clientY: rect.top + rect.height / 2,
    })

    const fire = (type, ratio, extra = {}) => {
      const p = pt(ratio)
      slider.dispatchEvent(
        new PointerEvent(type, {
          bubbles: true,
          cancelable: true,
          pointerId: 1,
          pointerType: 'mouse',
          clientX: p.clientX,
          clientY: p.clientY,
          ...extra,
        }),
      )
    }

    fire('pointerdown', 0.2)
    await new Promise((r) => setTimeout(r, 60))
    const afterDown = fill ? parseFloat(fill.style.width) : 0

    /* 关键：按住后移动到别处，fill 必须跟着走（这就是"能拖"） */
    fire('pointermove', 0.55)
    await new Promise((r) => setTimeout(r, 60))
    const afterMove = fill ? parseFloat(fill.style.width) : 0

    fire('pointermove', 0.8)
    await new Promise((r) => setTimeout(r, 60))
    const afterMove2 = fill ? parseFloat(fill.style.width) : 0

    fire('pointerup', 0.8)
    await new Promise((r) => setTimeout(r, 500))

    const videos = [...document.querySelectorAll('video')]
    const active = videos.find((v) => v.dataset.vid && v.duration)
    const seekRatio =
      active && active.duration ? active.currentTime / active.duration : null

    return {
      ok: true,
      before,
      afterDown,
      afterMove,
      afterMove2,
      seekRatio,
      scrubbingAttr: slider.getAttribute('data-scrubbing'),
    }
  })

  check('进度条存在', drag.ok === true, drag.reason ?? '')
  check(
    '按下即定位',
    Math.abs(drag.afterDown - 20) < 6,
    `fill=${drag.afterDown}%`,
  )
  check(
    '拖动时视觉跟随（0.2→0.55）',
    drag.afterMove > drag.afterDown + 20,
    `${drag.afterDown}% → ${drag.afterMove}%`,
  )
  check(
    '继续拖动（0.55→0.8）',
    drag.afterMove2 > drag.afterMove + 15,
    `${drag.afterMove}% → ${drag.afterMove2}%`,
  )
  check(
    '松手后视频跳到该位置',
    drag.seekRatio !== null && Math.abs(drag.seekRatio - 0.8) < 0.15,
    `seekRatio=${drag.seekRatio?.toFixed(2)}`,
  )
  check('拖动结束后 data-scrubbing 被清除', drag.scrubbingAttr === null)

  /* ── 2. 默认静音不被暂停/播放打断 ── */
  const mute = await page.evaluate(async () => {
    const setPref = async (value) => {
      await fetch('/api/settings', {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ playback: { mutedByDefault: value } }),
      })
    }
    await setPref(true)
    return { ok: true }
  })

  /* 重新加载，让 mutedByDefault 生效 */
  await page.reload({ waitUntil: 'networkidle0' })
  await new Promise((r) => setTimeout(r, 2200))

  const state1 = await page.evaluate(() => {
    const v = [...document.querySelectorAll('video')].find((x) => x.dataset.vid)
    return { muted: v?.muted ?? null, paused: v?.paused ?? null }
  })
  check('默认静音已生效', state1.muted === true, `muted=${state1.muted}`)

  /* 点暂停 → 再点播放，静音状态必须保持 */
  const toggle = await page.evaluate(async () => {
    const btn = [...document.querySelectorAll('button')].find(
      (b) => b.getAttribute('aria-label') === '暂停' || b.getAttribute('aria-label') === '播放',
    )
    const v = () => [...document.querySelectorAll('video')].find((x) => x.dataset.vid)
    const before = v()?.muted

    btn?.click()
    await new Promise((r) => setTimeout(r, 600))
    const afterPause = v()?.muted

    const btn2 = [...document.querySelectorAll('button')].find(
      (b) => b.getAttribute('aria-label') === '暂停' || b.getAttribute('aria-label') === '播放',
    )
    btn2?.click()
    await new Promise((r) => setTimeout(r, 600))
    const afterPlay = v()?.muted

    return { before, afterPause, afterPlay }
  })

  check(
    '暂停后仍静音',
    toggle.afterPause === true,
    JSON.stringify(toggle),
  )
  check(
    '再次播放后仍静音（关键）',
    toggle.afterPlay === true,
    JSON.stringify(toggle),
  )

  /* 手动解除静音要能生效 */
  const manualUnmute = await page.evaluate(async () => {
    const btn = [...document.querySelectorAll('button')].find(
      (b) => b.getAttribute('aria-label') === '取消静音',
    )
    btn?.click()
    await new Promise((r) => setTimeout(r, 500))
    const v = [...document.querySelectorAll('video')].find((x) => x.dataset.vid)
    return { muted: v?.muted }
  })
  check('手动点静音键可以取消静音', manualUnmute.muted === false, `muted=${manualUnmute.muted}`)

  /* 恢复默认设置 */
  await page.evaluate(() =>
    fetch('/api/settings', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ playback: { mutedByDefault: true } }),
    }),
  )

  await page.close()

  /* ── 触控设备上拖动不应触发切换视频 ── */
  const touchPage = await open('/', true)
  const touchDrag = await touchPage.evaluate(async () => {
    const slider = document.querySelector('.slider')
    const rect = slider.getBoundingClientRect()
    const titleBefore = document.querySelector('.stage-overlay-title')?.textContent

    const ev = (type, ratio) => {
      const x = rect.left + rect.width * ratio
      const y = rect.top + rect.height / 2
      const t = new Touch({ identifier: 1, target: slider, clientX: x, clientY: y })
      return new TouchEvent(type, {
        bubbles: true,
        cancelable: true,
        touches: type === 'touchend' ? [] : [t],
        changedTouches: [t],
      })
    }
    slider.dispatchEvent(ev('touchstart', 0.3))
    slider.dispatchEvent(ev('touchmove', 0.7))
    slider.dispatchEvent(ev('touchend', 0.7))
    await new Promise((r) => setTimeout(r, 900))
    const titleAfter = document.querySelector('.stage-overlay-title')?.textContent
    return { titleBefore, titleAfter }
  })
  check(
    '触控拖动进度条不会切走视频',
    touchDrag.titleBefore === touchDrag.titleAfter,
    `${touchDrag.titleBefore} → ${touchDrag.titleAfter}`,
  )
  await touchPage.close()
} finally {
  await browser.close()
}

const passed = results.filter(Boolean).length
console.log(`\n${passed}/${results.length} 通过`)
process.exit(passed === results.length ? 0 : 1)
