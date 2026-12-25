// 只有单调且从零开始的原帧序，才可在时间损坏时用固定频率近似。
export function timeline(rows, fps) {
  const ordered = (values) => values.every((v, i) => Number.isFinite(v) && (!i || v > values[i - 1]))
  const stamps = rows.map((r) => r.seconds)
  if (ordered(stamps)) return { times: stamps.map((t) => t - stamps[0]), mode: 'exact' }
  const frames = rows.map((r) => r.frame)
  if (frames[0] === 0 && ordered(frames) && frames.every(Number.isSafeInteger) && fps > 0) {
    return { times: frames.map((f) => f / fps), mode: 'approximate' }
  }
  return { times: rows.map((_, i) => i), mode: 'unmapped' }
}

export function nearest(times, seconds) {
  return times.reduce((best, t, i) => (Math.abs(t - seconds) < Math.abs(times[best] - seconds) ? i : best), 0)
}

export function sourceTime(clip, seconds) {
  if (clip?.startUs == null || clip.endUs == null || seconds < 0 || !Number.isFinite(seconds)) return null
  const result = clip.startUs + Math.round(seconds * 1e6)
  return result < clip.endUs ? result : null
}
