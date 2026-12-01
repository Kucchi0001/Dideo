/**
 * 验证「添加目录」在两套环境下的行为：
 *   A 有挂载 —— 输入框可编辑，能成功添加子目录
 *   B 无挂载 —— 输入框仍可编辑，但添加时给出明确原因
 */
import puppeteer from 'puppeteer-core'

const CHROME =
  process.env.CHROME_PATH ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
const WITH_MOUNT = process.argv[2] ?? 'http://127.0.0.1:2430'
const NO_MOUNT = process.argv[3] ?? 'http://127.0.0.1:2431'

const results = []
const check = (label, ok, detail = '') => {
  results.push(ok)
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${label}${detail ? `  (${detail})` : ''}`)
}

const browser = await puppeteer.launch({
  executablePath: CHROME,
  headless: true,
  args: ['--hide-scrollbars', '--no-first-run'],
})

async function open(base) {
  const page = await browser.newPage()
  await page.setViewport({ width: 1440, height: 1000, deviceScaleFactor: 1 })
  await page.goto(base + '/settings', { waitUntil: 'networkidle0', timeout: 30000 })
  await new Promise((r) => setTimeout(r, 1800))
  return page
}

async function probeAddArea(page) {
  return page.evaluate(() => {
    const input = document.querySelector('#settings-media input')
    if (!input) return { found: false }
    const box = input.closest('#settings-media')
    const hint = [...box.querySelectorAll('p')].map((p) => p.textContent?.trim() ?? '')
    return {
      found: true,
      disabled: input.disabled,
      readOnly: input.readOnly,
      placeholder: input.placeholder,
      hints: hint.filter(Boolean),
    }
  })
}

try {
  /* ── A：有挂载 ── */
  console.log('=== A 有挂载环境 ===')
  let page = await open(WITH_MOUNT)
  let info = await probeAddArea(page)
  check('输入框存在', info.found === true)
  check('输入框未被禁用', info.disabled === false, `disabled=${info.disabled}`)
  check('placeholder 给出示例路径', Boolean(info.placeholder), info.placeholder)

  const typed = await page.evaluate(async () => {
    const input = document.querySelector('#settings-media input')
    input.focus()
    const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set
    setter.call(input, '/videos/movies')
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await new Promise((r) => setTimeout(r, 250))
    return input.value
  })
  check('可以真实输入文字', typed === '/videos/movies', `value=${typed}`)

  const added = await page.evaluate(async () => {
    const box = document.getElementById('settings-media')
    const btn = [...box.querySelectorAll('button')].find((b) => b.textContent?.trim() === '添加')
    btn?.click()
    await new Promise((r) => setTimeout(r, 1800))
    const rows = [...box.querySelectorAll('.mono')]
      .map((el) => el.textContent?.trim() ?? '')
      .filter((t) => t.startsWith('/'))
    return { paths: rows, btnDisabled: btn?.disabled }
  })
  check('添加后目录列表出现新路径', added.paths.includes('/videos/movies'), JSON.stringify(added.paths))
  await page.close()

  /* ── B：无挂载 ── */
  console.log('\n=== B 无挂载环境（你的情况）===')
  page = await open(NO_MOUNT)
  info = await probeAddArea(page)
  check('输入框依然存在', info.found === true)
  check('输入框不再被禁用', info.disabled === false, `disabled=${info.disabled}`)
  check(
    '给出了不能添加的原因',
    info.hints.some((h) => h.includes('还没有挂载')),
    JSON.stringify(info.hints),
  )

  const typedB = await page.evaluate(async () => {
    const input = document.querySelector('#settings-media input')
    input.focus()
    const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set
    setter.call(input, '/videos')
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await new Promise((r) => setTimeout(r, 250))
    return input.value
  })
  check('无挂载时仍能输入', typedB === '/videos', `value=${typedB}`)

  const attempt = await page.evaluate(async () => {
    const box = document.getElementById('settings-media')
    const btn = [...box.querySelectorAll('button')].find((b) => b.textContent?.trim() === '添加')
    btn?.click()
    await new Promise((r) => setTimeout(r, 1800))
    const msgs = [...box.querySelectorAll('p')]
      .map((p) => p.textContent?.trim() ?? '')
      .filter(Boolean)
    return msgs
  })
  check(
    '点击添加后给出具体错误',
    attempt.some((m) => m.includes('允许') || m.includes('目录') || m.includes('不存在')),
    JSON.stringify(attempt),
  )
  await page.close()
} finally {
  await browser.close()
}

const passed = results.filter(Boolean).length
console.log(`\n${passed}/${results.length} 通过`)
process.exit(passed === results.length ? 0 : 1)
