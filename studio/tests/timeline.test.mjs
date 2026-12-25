import test from 'node:test'
import assert from 'node:assert/strict'
import { timeline, sourceTime, nearest } from '../src/timeline.mjs'

test('共享视频偏移和右边界', () => {
  const clip = { startUs: 12000000, endUs: 17000000 }
  assert.equal(sourceTime(clip, 0.8), 12800000)
  assert.equal(sourceTime(clip, 5), null)
  assert.equal(sourceTime(clip, -1), null)
  assert.equal(sourceTime({ startUs: 16100000, endUs: 27900000 }, 11.699999809265137), 27800000)
  assert.equal(nearest([0, 0.1, 0.3], 0.28), 2)
})

test('损坏时间仅在具有可信帧号时降级', () => {
  const rows = [
    { frame: 0, seconds: 2 },
    { frame: 2, seconds: 2 },
  ]
  assert.deepEqual(timeline(rows, 10), { mode: 'approximate', times: [0, 0.2] })
  rows[1].frame = 0
  assert.equal(timeline(rows, 10).mode, 'unmapped')
  rows[1].seconds = 3
  assert.deepEqual(timeline(rows, 10), { mode: 'exact', times: [0, 1] })
})
