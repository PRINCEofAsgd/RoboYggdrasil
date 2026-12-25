import React, { useEffect, useMemo, useRef, useState } from 'react'
import { createRoot } from 'react-dom/client'
import {
  Activity,
  ArrowLeft,
  ArrowRight,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  CircleAlert,
  GitCompareArrows,
  Layers,
  ListFilter,
  Monitor,
  Pause,
  Play,
  ScanLine,
  VideoOff,
  Workflow,
} from 'lucide-react'
import { timeline, nearest, sourceTime } from './timeline.mjs'
import './style.css'

const titles = { Q01: '文件与结构', Q02: '帧号连续性', Q03: '时间间隔', Q04: '数值有效性', Q05: '视频覆盖' }
const states = { PASS: '通过', ISSUES: '发现问题', INCOMPLETE: '未完成', NOT_APPLICABLE: '不适用' }
const types = {
  gap: '帧号缺口',
  reverse: '倒序',
  duplicate: '重复',
  non_finite: '非有限值',
  interval: '采样间隔偏差',
  missing_file: '文件缺失',
  shape: '向量形状错误',
  dtype: '类型错误',
  missing_column: '缺少列',
  range: '越界',
  missing_camera: '缺少相机',
  truncated: '视频截短',
  sample_coverage: '片段覆盖不足',
  null_value: '空值',
}
const pct = (x) => (x == null ? '无数据' : (x * 100).toFixed(2) + '%')
const clock = (t) => (Number.isFinite(t) ? t.toFixed(3) + ' s' : '—')
const value = (v) => (typeof v === 'number' ? +v.toFixed(4) : (v ?? '—'))
const label = (f) => (f.camera || f.field) + (f.dimension == null ? '' : '[' + f.dimension + ']')
const number = (n) => String(n).padStart(3, '0')
const pageSize = 6

function useJson(path) {
  const [state, set] = useState({})
  useEffect(() => {
    if (!path) return
    const controller = new AbortController()
    fetch('/api/' + path, { signal: controller.signal })
      .then((res) => {
        if (!res.ok) throw Error('无法读取报告或轨迹，请检查服务和源清单')
        return res.json()
      })
      .then((data) => set({ path, data }))
      .catch((e) => {
        if (!controller.signal.aborted) set({ path, error: e.message })
      })
    return () => controller.abort()
  }, [path])
  return path && state.path === path ? state : {}
}

function Header({ report }) {
  const s = report?.summary
  return (
    <>
      <header>
        <div className="wrap bar">
          <div className="mark">
            <Workflow size={21} />
          </div>
          <strong>RoboYggdrasil</strong>
          <span className="studio">Studio</span>
          <span className="spacer" />
          <Monitor size={15} /> 本地只读
        </div>
      </header>
      {s && (
        <section className="wrap overview">
          <div className="title">
            <small>轨迹质检 / {report.run.ruleVersion}</small>
            <h1>{report.run.source}</h1>
            <code title={report.run.revision}>{report.run.revision.slice(0, 14)}</code> · {report.run.fps} Hz
          </div>
          <div className="metrics">
            {[
              ['轨迹数', s.episodes],
              ['读取帧数', s.frames.toLocaleString('en-US')],
              ['检查覆盖率', pct(s.coverageRate)],
              ['通过率', pct(s.passRate)],
              ['异常数', s.findingCount],
            ].map(([name, v]) => (
              <div key={name}>
                <small>{name}</small>
                <b>{v}</b>
              </div>
            ))}
          </div>
        </section>
      )}
    </>
  )
}

function Findings({ report, selected, onSelect }) {
  const [filter, setFilter] = useState({ episode: '', rule: '', severity: '' })
  const [page, setPage] = useState(1)
  const params = new URLSearchParams({ page, size: pageSize })
  for (const [key, v] of Object.entries(filter)) if (v !== '') params.set(key, v)
  const { data, error } = useJson('findings?' + params)
  const select = (key, title, items) => (
    <select
      aria-label={title}
      value={filter[key]}
      onChange={(e) => {
        setFilter({ ...filter, [key]: e.target.value })
        setPage(1)
        onSelect(null)
      }}
    >
      <option value="">{title}</option>
      {items.map(([k, v]) => (
        <option key={k} value={k}>
          {v}
        </option>
      ))}
    </select>
  )
  const trace = Object.values(filter).some(Boolean)
  return (
    <aside className="panel">
      <div className="panelHead">
        <ListFilter size={17} />
        <b>异常明细</b>
        <span className="count">{data?.total ?? '…'}</span>
      </div>
      <div className="filters">
        {select(
          'episode',
          '全部轨迹',
          report.episodes.map((i) => [i, '#' + number(i)]),
        )}
        {select(
          'rule',
          '全部规则',
          report.run.rules.map((r) => [r.id, r.id + ' ' + titles[r.id]]),
        )}
        {select('severity', '严重性', [
          ['ERROR', '阻断'],
          ['WARNING', '警告'],
        ])}
      </div>
      <div className="findings">
        {error ? (
          <p role="alert">{error}</p>
        ) : !data ? (
          <p>正在读取…</p>
        ) : !data.total ? (
          <div className="empty">
            {report.summary.states.INCOMPLETE ? <CircleAlert /> : <CheckCircle2 />}
            <b>{trace ? '没有匹配异常' : report.summary.states.INCOMPLETE ? '检查尚未完成' : '未发现异常'}</b>
            <span>
              {trace
                ? '调整筛选条件后重试'
                : report.summary.states.INCOMPLETE
                  ? '查看检查覆盖了解缺少的依赖'
                  : '可选择任意轨迹进行复核'}
            </span>
          </div>
        ) : (
          data.items.map((f, i) => (
            <button
              key={i}
              className={'item ' + (JSON.stringify(f) === JSON.stringify(selected) ? 'selected' : '')}
              onClick={() => onSelect(f)}
            >
              <div>
                <span className={'tag ' + f.severity}>{f.severity === 'ERROR' ? '阻断' : '警告'}</span>
                <code>{f.rule}</code> <b>{types[f.type] || f.type}</b>
                <ChevronRight size={15} />
              </div>
              <small>
                轨迹 #{number(f.episode)} · {label(f)} {f.row != null && '· 行 ' + f.row}
              </small>
            </button>
          ))
        )}
      </div>
      <div className="pages">
        <small>共 {data?.total ?? 0} 条</small>
        <span className="spacer" />
        <button aria-label="上一页" disabled={page <= 1} onClick={() => setPage(page - 1)}>
          <ChevronLeft />
        </button>
        {page} / {Math.max(1, Math.ceil((data?.total || 0) / pageSize))}
        <button
          aria-label="下一页"
          disabled={!data || page * pageSize >= data.total}
          onClick={() => setPage(page + 1)}
        >
          <ChevronRight />
        </button>
      </div>
    </aside>
  )
}

function Plot({ rows, times, index, field, finding, onSeek }) {
  const series = rows.map((r) => r[field] || [])
  const dims = Math.max(0, ...series.map((a) => a.length))
  const values = series.flat().filter(Number.isFinite)
  const min = Math.min(...values),
    max = Math.max(...values)
  const x = (i) => 12 + (476 * times[i]) / (times.at(-1) || 1)
  const y = (v) => 95 - (82 * (v - min)) / (max - min || 1)
  const colors = ['#007f78', '#865ac9', '#d5842d', '#4c74ba']
  const highlighted = finding?.field === (field === 'state' ? 'observation.state' : 'action')
  function seek(e) {
    const box = e.currentTarget.getBoundingClientRect()
    const t = ((((e.clientX - box.left) / box.width) * 500 - 12) / 476) * times.at(-1)
    onSeek(nearest(times, t))
  }
  return (
    <section className={'plot ' + (highlighted ? 'emphasis' : '')}>
      <div>
        <b>{field === 'state' ? '状态' : '动作'}</b>
        {Array.from({ length: dims }, (_, d) => (
          <code
            key={d}
            style={{ color: colors[d % 4] }}
            className={highlighted && finding.dimension === d ? 'focus' : ''}
          >
            [{d}] {value(series[index]?.[d])}
          </code>
        ))}
      </div>
      {!values.length ? (
        <small>没有可读的数值</small>
      ) : (
        <svg
          viewBox="0 0 500 108"
          preserveAspectRatio="none"
          aria-label={field + ' 曲线'}
          onPointerDown={(e) => {
            e.currentTarget.setPointerCapture(e.pointerId)
            seek(e)
          }}
          onPointerMove={(e) => {
            if (e.currentTarget.hasPointerCapture(e.pointerId)) seek(e)
          }}
        >
          {[15, 55, 95].map((a) => (
            <line key={a} x1="12" x2="488" y1={a} y2={a} stroke="#e4eae9" strokeDasharray="4 4" />
          ))}
          {Array.from({ length: dims }, (_, d) => (
            <path
              key={d}
              fill="none"
              stroke={colors[d % 4]}
              strokeWidth={highlighted && finding.dimension === d ? 3 : 1.8}
              vectorEffect="non-scaling-stroke"
              d={series
                .map((a, i) =>
                  Number.isFinite(a[d])
                    ? (Number.isFinite(series[i - 1]?.[d]) ? 'L' : 'M') + x(i) + ' ' + y(a[d])
                    : '',
                )
                .join(' ')}
            />
          ))}
          <line x1={x(index)} x2={x(index)} y1="3" y2="105" stroke="#182e34" strokeWidth="1.5" />
          {series.map((a, i) =>
            finding && [finding.row, finding.previousRow].includes(rows[i].row) ? (
              <g key={i}>
                <line x1={x(i)} x2={x(i)} y1="3" y2="105" stroke="#e35e37" strokeDasharray="3 2" />
                {a.map(
                  (v, d) => Number.isFinite(v) && <circle key={d} cx={x(i)} cy={y(v)} r="4" fill="#e35e37" />,
                )}
              </g>
            ) : null,
          )}
        </svg>
      )}
    </section>
  )
}

function Evidence({ finding: f, back }) {
  return (
    f && (
      <div className="evidence">
        <div>
          <b>
            {f.rule} · {types[f.type] || f.type}
          </b>
          <code>{label(f)}</code>
          <span className="spacer" />
          <button onClick={back}>
            <ArrowLeft size={14} />
            返回列表
          </button>
        </div>
        <dl>
          <dt>预期</dt>
          <dd>{f.expected}</dd>
          <dt>实测</dt>
          <dd>{f.actual}</dd>
          <dt>位置</dt>
          <dd>
            {f.path} {f.row != null && '· 行 ' + (f.previousRow != null ? f.previousRow + ' → ' : '') + f.row}
          </dd>
        </dl>
      </div>
    )
  )
}

function usePreview(id, camera) {
  const [state, set] = useState({})
  useEffect(() => {
    if (!camera) return
    const controller = new AbortController()
    let url
    fetch('/api/episodes/' + id + '/media/' + encodeURIComponent(camera), { signal: controller.signal })
      .then(async (res) => {
        if (!res.ok) throw Error((await res.json()).error || '无法读取片段')
        const blob = await res.blob()
        if (!controller.signal.aborted) {
          url = URL.createObjectURL(blob)
          set({ camera, url })
        }
      })
      .catch((e) => {
        if (!controller.signal.aborted) set({ camera, error: e.message })
      })
    return () => {
      controller.abort()
      if (url) URL.revokeObjectURL(url)
    }
  }, [id, camera])
  return state.camera === camera ? state : {}
}

function Playback({ data, report, finding }) {
  const { episode, rows } = data
  const id = episode.id.episodeIndex,
    cameras = Object.keys(episode.cameras)
  const [camera, setCamera] = useState(finding?.camera || cameras[0])
  const clip = episode.cameras[camera]
  const [index, setIndex] = useState(0)
  const [actual, setActual] = useState(null)
  const [playing, setPlaying] = useState(false)
  const [error, setError] = useState('')
  const player = useRef()
  const { times, mode } = useMemo(() => timeline(rows, report.run.fps), [rows, report])
  const preview = usePreview(id, camera)
  const target = mode === 'unmapped' ? null : sourceTime(clip, times[index])
  const current = rows[index]
  function seek(i) {
    const video = player.current
    video?.pause()
    setIndex(i)
    const position = mode === 'unmapped' ? null : sourceTime(clip, times[i])
    if (video && position != null) {
      // 按索引的微秒精度跳转，避免 float32 时间恰好落在上一帧末尾。
      const local = (position - clip.startUs) / 1e6
      if (video.currentTime !== local) {
        setActual(null)
        video.currentTime = local
      }
    }
  }
  useEffect(() => {
    if (finding?.camera) setCamera(finding.camera)
    seek(
      Math.max(
        0,
        rows.findIndex((row) => row.row === finding?.row),
      ),
    )
  }, [finding])
  useEffect(() => {
    setError('')
    setActual(null)
    setPlaying(false)
  }, [camera])
  useEffect(() => {
    const v = player.current
    if (!v || !v.requestVideoFrameCallback) return
    let token
    function frame(_, meta) {
      setActual(meta.mediaTime)
      if (!v.paused && mode !== 'unmapped') setIndex(nearest(times, meta.mediaTime))
      token = v.requestVideoFrameCallback(frame)
    }
    token = v.requestVideoFrameCallback(frame)
    return () => v.cancelVideoFrameCallback(token)
  }, [preview.url])
  function update(e) {
    const v = e.currentTarget
    if (v.currentTime * 1e6 >= clip.endUs - clip.startUs) {
      v.pause()
      if (rows.length) setIndex(rows.length - 1)
      return
    }
    if (!v.requestVideoFrameCallback) setActual(v.currentTime)
    if (!v.paused && mode !== 'unmapped') setIndex(nearest(times, v.currentTime))
  }
  const message = error || preview.error || (!camera ? '没有相机引用' : '')
  return (
    <>
      <div className="stage">
        <div className="videoBox">
          {message ? (
            <div className="empty">
              <VideoOff />
              <span>{message}</span>
            </div>
          ) : preview.url ? (
            <video
              aria-label="轨迹预览"
              ref={player}
              src={preview.url}
              muted
              playsInline
              onLoadedMetadata={() => {
                if (target != null) player.current.currentTime = (target - clip.startUs) / 1e6
              }}
              onError={() => setError('浏览器无法解码 H.264 预览')}
              onPlay={() => setPlaying(true)}
              onPause={() => setPlaying(false)}
              onTimeUpdate={update}
              onEnded={() => {
                setPlaying(false)
                if (rows.length) setIndex(rows.length - 1)
              }}
            />
          ) : (
            <span>正在生成片段预览…</span>
          )}
          {camera && (
            <select
              className="camera"
              aria-label="相机"
              value={camera}
              onChange={(e) => setCamera(e.target.value)}
            >
              {cameras.map((key) => (
                <option key={key}>{key}</option>
              ))}
            </select>
          )}
        </div>
        <div className="plots">
          {current ? (
            ['state', 'action'].map((field) => (
              <Plot key={field} {...{ rows, times, index, field, finding }} onSeek={seek} />
            ))
          ) : (
            <p>{data.error || '没有轨迹行'}</p>
          )}
        </div>
      </div>
      {current && (
        <>
          <div className="transport">
            <button aria-label="上一帧" disabled={index === 0} onClick={() => seek(index - 1)}>
              <ChevronLeft />
            </button>
            <button
              className="play"
              aria-label={playing ? '暂停' : '播放'}
              disabled={!preview.url || !!message || target == null}
              onClick={() => {
                const v = player.current
                if (playing) v.pause()
                else {
                  if (v.ended) seek(0)
                  v.play().catch(() => setError('预览播放失败'))
                }
              }}
            >
              {playing ? <Pause size={16} /> : <Play size={16} />}
            </button>
            <button aria-label="下一帧" disabled={index === rows.length - 1} onClick={() => seek(index + 1)}>
              <ChevronRight />
            </button>
            <input
              aria-label="源行定位"
              type="range"
              min="0"
              max={rows.length - 1}
              value={index}
              onChange={(e) => seek(+e.target.value)}
            />
            <code>
              帧 {current.frame ?? '—'} · 行 {current.row}
            </code>
          </div>
          <div className="timings">
            <span>
              原始时间 <code>{clock(current.seconds)}</code>
            </span>
            <span>
              目标 <code data-time="target">{clock(target == null ? null : target / 1e6)}</code>
            </span>
            <span>
              画面{' '}
              <code data-time="actual">
                {clock(actual == null || target == null ? null : clip.startUs / 1e6 + actual)}
              </code>
            </span>
          </div>
          {mode === 'approximate' && <p className="warning">时间戳异常，已按原帧号和采样率近似定位。</p>}
          {target == null && <p className="warning">缺少可靠时间映射或超出片段，只定位源行。</p>}
        </>
      )}
    </>
  )
}

function Detail({ report, id, onChange, finding, back }) {
  const { data, error } = useJson('episodes/' + id)
  const pos = report.episodes.indexOf(id)
  return (
    <section className="panel detail">
      <div className="panelHead">
        <ScanLine size={18} />
        <select value={id} aria-label="复核轨迹" onChange={(e) => onChange(+e.target.value)}>
          {report.episodes.map((i) => (
            <option key={i} value={i}>
              轨迹 #{number(i)}
            </option>
          ))}
        </select>
        <small>{data && data.rows.length + ' 帧'}</small>
        <span className="spacer" />
        <button aria-label="上一轨迹" disabled={!pos} onClick={() => onChange(report.episodes[pos - 1])}>
          <ArrowLeft />
        </button>
        <button
          aria-label="下一轨迹"
          disabled={pos === report.episodes.length - 1}
          onClick={() => onChange(report.episodes[pos + 1])}
        >
          <ArrowRight />
        </button>
      </div>
      {error ? (
        <p role="alert">{error}</p>
      ) : data ? (
        <Playback key={id} {...{ data, report, finding }} />
      ) : (
        <p>正在读取轨迹…</p>
      )}
      <Evidence finding={finding} back={back} />
      <div className="badges">
        {report.coverage
          .filter((c) => c.episode === id)
          .map((c) => (
            <span className={'tag ' + c.status} key={c.rule} title={c.reason}>
              {c.rule} {states[c.status]}
            </span>
          ))}
      </div>
    </section>
  )
}

function Coverage({ report, open }) {
  const [id, setId] = useState('')
  const [status, setStatus] = useState('')
  return (
    <section className="panel tablePanel">
      <div className="panelHead">
        <Layers size={18} />
        <b>检查覆盖</b>
        <small>
          {report.summary.completed} / {report.summary.required} 条应检轨迹已完成
        </small>
        <span className="spacer" />
        <select aria-label="覆盖轨迹" value={id} onChange={(e) => setId(e.target.value)}>
          <option value="">全部轨迹</option>
          {report.episodes.map((i) => (
            <option key={i} value={i}>
              #{number(i)}
            </option>
          ))}
        </select>
        <select aria-label="检查状态" value={status} onChange={(e) => setStatus(e.target.value)}>
          <option value="">全部状态</option>
          {Object.entries(states).map(([k, v]) => (
            <option key={k} value={k}>
              {v}
            </option>
          ))}
        </select>
      </div>
      <table>
        <thead>
          <tr>
            <th>轨迹</th>
            <th>规则</th>
            <th>状态</th>
            <th>依据 / 实际探测点</th>
          </tr>
        </thead>
        <tbody>
          {report.coverage
            .filter((c) => (!id || +id === c.episode) && (!status || status === c.status))
            .map((c) => (
              <tr key={c.episode + c.rule}>
                <td>
                  <button onClick={() => open(c.episode)}>#{number(c.episode)} ↗</button>
                </td>
                <td>
                  {c.rule} {titles[c.rule]}
                </td>
                <td>
                  <span className={'tag ' + c.status}>{states[c.status]}</span>
                </td>
                <td>
                  {c.reason || '—'}{' '}
                  {c.probes.map((p, i) => (
                    <small key={i}>
                      {' '}
                      {p.camera} {p.actualUs == null ? '—' : clock(p.actualUs / 1e6)}
                    </small>
                  ))}
                </td>
              </tr>
            ))}
        </tbody>
      </table>
    </section>
  )
}

function Changes({ select }) {
  const { data, error } = useJson('comparison')
  if (!data) return <p>{error || '正在比较…'}</p>
  return (
    <section className="panel changes">
      <h2>与基线报告比较</h2>
      {Object.entries({ added: '新增', resolved: '消失', persistent: '持续', incomparable: '不可比' }).map(
        ([key, title]) => (
          <div key={key}>
            <b>
              {title} · {data[key].length}
            </b>
            {data[key].map((f, i) => (
              <button key={i} disabled={key === 'incomparable'} onClick={() => select(f)}>
                #{number(f.episode)} · {f.rule} {types[f.type] || f.type} · {label(f)} · {f.actual}
              </button>
            ))}
          </div>
        ),
      )}
      <h3>规则配置变化 · {data.configurationChanges.length}</h3>
      {data.configurationChanges.map((c) => (
        <p key={c.rule}>
          {c.rule}　{c.before?.version || '未检查'} {JSON.stringify(c.before?.parameters)}
          {' → '}
          {c.after?.version || '未检查'} {JSON.stringify(c.after?.parameters)}
        </p>
      ))}
      <h3>检查状态变化 · {data.coverageChanges.length}</h3>
      {data.coverageChanges.map((c) => (
        <p key={c.episode + c.rule}>
          #{number(c.episode)} · {c.rule}　{states[c.before] || '未检查'} → {states[c.after] || '未检查'}
        </p>
      ))}
    </section>
  )
}

function Workspace({ report }) {
  const [id, setId] = useState(report.episodes[0])
  const [finding, setFinding] = useState(null)
  const [tab, setTab] = useState(0)
  const [returnTab, setReturn] = useState(0)
  function select(f, from = 0) {
    setFinding(f)
    setReturn(from)
    if (f) setId(f.episode)
    setTab(0)
  }
  function open(i) {
    setId(i)
    select(null)
  }
  return (
    <main className="wrap">
      <nav>
        <button aria-pressed={tab === 0} onClick={() => setTab(0)}>
          <Activity />
          轨迹复核
        </button>
        <button aria-pressed={tab === 1} onClick={() => setTab(1)}>
          <Layers />
          检查覆盖
        </button>
        {report.hasComparison && (
          <button aria-pressed={tab === 2} onClick={() => setTab(2)}>
            <GitCompareArrows />
            运行差异
          </button>
        )}
        <span className="spacer" />
        <small>{new Date(report.run.startedAt).toLocaleString('zh-CN', { hour12: false })}</small>
      </nav>
      <div className="layout" hidden={tab !== 0}>
        <Findings report={report} selected={finding} onSelect={select} />
        {tab === 0 && (
          <Detail
            {...{ report, id, finding }}
            onChange={open}
            back={() => {
              setFinding(null)
              setTab(returnTab)
            }}
          />
        )}
      </div>
      {tab === 1 && <Coverage {...{ report, open }} />}
      {tab === 2 && <Changes select={(f) => select(f, 2)} />}
    </main>
  )
}

function App() {
  const { data, error } = useJson('report')
  return (
    <>
      <Header report={data} />
      {error ? (
        <p role="alert">报告读取失败 · {error}</p>
      ) : data ? (
        <Workspace report={data} />
      ) : (
        <p>正在读取报告…</p>
      )}
    </>
  )
}
createRoot(document.getElementById('root')).render(<App />)
