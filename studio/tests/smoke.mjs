// 由本地验收脚本启动选定报告后执行，Chrome 使用独立临时配置。
import { chromium } from 'playwright-core'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'

const [url, folder, output] = process.argv.slice(2)
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const page = await browser.newPage({ viewport: { width: 1330, height: 900 } })
page.setDefaultTimeout(10000)
const errors = []
page.on('pageerror', (err) => {
  errors.push(err.message)
  console.error(err.message)
})
page.on('response', (res) => {
  if (res.status() >= 400) console.log(res.status(), res.url())
})
const button = (name) => page.getByRole('button', { name, exact: true })
const click = (name) => button(name).click()
async function api(path, status = 200) {
  const res = await page.request.get(url + 'api/' + path)
  assert.equal(res.status(), status, path)
  return res
}
async function verifyPosition(target) {
  await page.waitForFunction((seconds) => {
    const get = (field) => parseFloat(document.querySelector('[data-time=' + field + ']')?.textContent)
    return Math.abs(get('target') - seconds) < 0.002 && Math.abs(get('actual') - seconds) < 0.002
  }, target)
  console.log(await page.locator('.timings').innerText())
}
try {
  await page.goto(url)
  await page.waitForSelector('.detail')
  const report = await (await api('report')).json()
  const summary = JSON.parse(await readFile(folder + '/summary.json'))
  assert.deepEqual(report.summary, summary)
  assert.equal((await page.request.post(url + 'api/report')).status(), 403)
  assert.equal((await page.request.get(url + 'api/report', { headers: { Origin: 'https://example.org' } })).status(), 403)
  assert.equal((await (await api('findings')).json()).total, summary.findingCount)
  await api('episodes/99999999', 404)
  await api('episodes/0/media/unknown', 404)
  await api('episodes/0/media/observation.image?atUs=-1', 416)
  await api('episodes/0/media/observation.image?atUs=99999999999', 416)
  await api('files?path=outside-report.txt', 404)
  if (folder.endsWith('missing-media') || output.endsWith('no-ffmpeg')) {
    await page.getByText(/源视频缺失|请检查 FFmpeg/).waitFor()
    assert.equal(await page.locator('.plot').count(), 2)
  } else {
    await page.waitForSelector('video')
    await verifyPosition(0)
    if (folder.endsWith('paged')) {
      const disk = (await readFile(folder + '/findings.jsonl', 'utf8'))
        .trim()
        .split('\n')
        .map((line) => JSON.parse(line))
      const rows = disk.filter((f) => f.episode === 1 && f.rule === 'Q03' && f.severity === 'WARNING')
      const filtered = await (await api('findings?episode=1&rule=Q03&severity=WARNING&size=6&page=2')).json()
      assert.equal(filtered.total, rows.length)
      assert.deepEqual(filtered.items, rows.slice(6, 12))
      await click('下一页')
      await page.getByLabel('全部轨迹').selectOption('1')
      await page.getByLabel('全部规则').selectOption('Q03')
      await page.getByLabel('严重性').selectOption('WARNING')
      await page.waitForFunction((n) => +document.querySelector('.count')?.textContent === n, rows.length)
      assert.ok(await button('上一页').isDisabled())
      await click('下一页')
      await page.locator('.item').first().click()
      await page.getByText('返回列表').waitFor()
      assert.ok((await page.locator('.evidence').innerText()).includes(rows[6].actual))
      await page.getByText('返回列表').click()
      assert.ok(await button('上一页').isEnabled())
    }
    if (folder.endsWith('gap')) {
      await page.getByLabel('全部轨迹').selectOption('0')
      await page.getByLabel('全部规则').selectOption('Q02')
      await page.getByLabel('严重性').selectOption('ERROR')
      await page.waitForFunction(() => document.querySelectorAll('.item').length === 1)
      await page.locator('.item').first().click()
      await verifyPosition(0.3)
      assert.equal(await page.locator('.plot circle').count(), 8)
      await page.getByText('返回列表').click()
      assert.equal(await page.getByLabel('全部规则').inputValue(), 'Q02')
      await page.getByLabel('严重性').selectOption('WARNING')
      await page.getByText('没有匹配异常').waitFor()
      await page.getByLabel('严重性').selectOption('ERROR')
      await page.locator('.item').first().click()
    }
    if (folder.endsWith('first')) {
      await click('下一轨迹')
      await verifyPosition(16.1)
      await click('播放')
      await page.waitForFunction(() => document.querySelector('video').currentTime > 0.15)
      await click('暂停')
      const plot = await page.locator('.plot svg').first().boundingBox()
      await page.mouse.click(plot.x + plot.width * 0.5, plot.y + 12)
      await page.waitForFunction(() => document.querySelector('video').currentTime > 5)
      await page.getByLabel('源行定位').press('End')
      await verifyPosition(27.8)
      await click('上一帧')
      await verifyPosition(27.7)
      await click('播放')
      await page.waitForFunction(() => {
        const video = document.querySelector('video')
        return video.paused && video.currentTime >= 11.79 && video.duration <= 11.801
      })
      await click('上一轨迹')
      await verifyPosition(0)
      await page.getByLabel('源行定位').press('End')
      await verifyPosition(16)
    }
    if (folder.endsWith('nan-action')) {
      await page.locator('.item').first().click()
      await verifyPosition(0.7)
      assert.match(await page.locator('.focus').innerText(), /NaN/)
    }
    if (folder.endsWith('duplicate-time')) {
      await page.locator('.item').first().click()
      await page.getByText(/近似定位/).waitFor()
      await verifyPosition(0.2)
    }
  }
  await page.screenshot({ path: output + '.png' })
  if (report.hasComparison) {
    await click('运行差异')
    const diff = await (await api('comparison')).json()
    await page.getByText('新增 · ' + diff.added.length).waitFor()
    await page.getByText('消失 · ' + diff.resolved.length).waitFor()
  }
  await click('检查覆盖')
  await page.locator('tbody tr').first().waitFor()
  assert.equal(await page.locator('tbody tr').count(), report.coverage.length)
  await click('轨迹复核')
  await page.setViewportSize({ width: 390, height: 850 })
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
  await page.screenshot({ path: output + '-mobile.png', fullPage: true })
  assert.deepEqual(errors, [])
  console.log('OK', folder)
} catch (e) {
  console.log((await page.locator('body').innerText()).slice(0, 800))
  await page.screenshot({ path: output + '-failure.png' })
  throw e
} finally {
  await browser.close()
}
