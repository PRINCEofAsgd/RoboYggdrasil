# 质检报告

[数据包总览](README.md) · [导入结果](import.md) → **质检报告** → [比较结果](comparison.md)

先看 `summary.json` 了解检查了多少条轨迹，再查 `coverage.json` 确认哪些检查有结论，最后从 `findings.jsonl` 定位问题。作业成功只说明报告已经生成。

## 目录和入口

`make demo` 在 `runs/demo.<随机后缀>/report/` 生成下列五个文件。手动运行 `roboyggdrasil quality check` 时用 `--output` 指定新的报告目录。要重看已有报告，在仓库根目录执行 `make inspect REPORT="报告目录"`，把引号内的文字换成实际路径。

```text
report/
├── summary.json     整次检查的统计，对应 Studio 顶部数字
├── coverage.json    每条轨迹 × 每条选中规则的状态，对应“检查覆盖”
├── findings.jsonl   每行一条异常，对应“异常明细”
├── run.json         这次检查用了哪份数据、哪些规则和参数
└── complete.json    上面四个文件各自的 SHA-256
```

保留全部五个文件。`complete.json` 是以文件名为键、摘要字符串为值的对象。读取器核对摘要和汇总，不要手工改写报告。没有异常时 `findings.jsonl` 仍需存在，内容为空。回放还需要原来的导入清单、索引和源文件。

## 为什么删了一行，出现两条异常

默认规则版本为 `v1`。下表是 `small/gap` 在 `make demo` 中的实际结果。

| 规则 | 检查什么 | 轨迹 0 | 轨迹 1 |
| --- | --- | --- | --- |
| Q01 文件与结构 | 文件、列、类型和向量维度是否符合要求 | 通过 | 通过 |
| Q02 帧号连续性 | 相邻帧号是否递增 1，有无缺号、重复、倒序 | 阻断，1 跳到 3 | 通过 |
| Q03 时间间隔 | 时间是否有效、递增，间隔是否符合采样率 | 警告，间隔约 0.2 秒 | 通过 |
| Q04 数值有效性 | 状态和动作各维是否有 NaN、无穷值，是否超过明确声明的范围 | 通过 | 通过 |
| Q05 视频覆盖 | 片段能否覆盖采样，视频时长和首末抽查点是否符合预期 | 通过 | 通过 |

比较[缺帧前后的表格](pusht.md#对照删行前后)。轨迹 0 的文件行 1 和 2，帧号分别为 1 和 3，时间约为 0.1 和 0.3 秒。

- **Q02** 算出 `3 − 1 = 2`，期望为 1，缺少原帧 2。
- **Q03** 在 10 Hz 下期望间隔为 1 ÷ 10 = 0.1 秒。默认容差 1,000 微秒，允许 99～101 毫秒。实测约 200 毫秒，超出容差。原表使用单精度浮点数，报告中的 `200000.01043081284 µs` 约等于 0.2 秒。
- **Q05** 的视频仍有 10 个画面。轨迹 0 的首末抽查点 0 和 0.4 秒都有画面，最后一次采样再加一帧时长正好到 0.5 秒。此项通过只代表覆盖与抽查符合要求。

### 异常明细怎么读

`findings.jsonl` 每一行是独立的 JSON 对象。下面把演示中第一行的部分字段展开，方便阅读。

```json
{
  "episode": 0, "path": "data/chunk-000/file-000.parquet",
  "previousRow": 1, "row": 2, "previousFrame": 1, "frame": 3,
  "rule": "Q02", "severity": "ERROR", "type": "gap",
  "field": "frame_index", "expected": "相邻递增 1", "actual": "1 → 3"
}
```

| 字段 | 类型与含义 |
| --- | --- |
| `source`、`revision`、`episode` | 来源和修订字符串，加上整数轨迹编号，确定哪次演示 |
| `path`、`row`、`previousRow` | 相对源目录的路径、当前和前一条记录的文件内行号。行号从零开始，文件级问题可以没有行号 |
| `frame`、`previousFrame` | 原始帧号和前一帧号。未取得对应值时可为 `null` |
| `rule`、`version`、`severity`、`type` | 规则编号、版本、严重性、具体类型。`ERROR` 阻断通过，`WARNING` 单独出现时允许通过 |
| `field`、`dimension`、`camera` | 字段名、零基维度或相机键。不适用的位置可为 `null` |
| `expected`、`actual` | 期望与实测的文字描述。非有限数用字符串保存，例如 `"NaN"` |

换成合成的 `nan-action` 副本，Q04 记录的是 `episode=1, row=7, frame=2, field=action, dimension=1`。打开文件行 7 的动作向量，看**第二个**数，原先的 3 已被换成 NaN。

## 从检查覆盖算出顶部数字

`coverage.json` 是数组。每项的 `episode` 和 `rule` 指向一项检查，`status` 给出结论，`reason` 解释原因。`probes` 是媒体探测点数组，记录相机 `camera` 以及目标时间 `targetUs`、实际时间 `actualUs`、视频时长 `durationUs`，单位均为微秒。实际时间或时长可能取不到。

| 状态 | 如何理解 |
| --- | --- |
| `PASS` | 检查完成，未发现问题 |
| `ISSUES` | 检查完成，发现问题 |
| `INCOMPLETE` | 无法完成检查，已经取得的证据仍可保留 |
| `NOT_APPLICABLE` | 规则不适用，不影响该轨迹的完成判定 |

`summary.json` 中计数为整数，比率为 0 到 1 的数，分母为零时返回 `null`。演示数据可以手算如下。

| 字段 | 演示值 | 怎么算 |
| --- | --- | --- |
| `episodes`、`frames` | 2、9 | 选了两条轨迹，实际从表中读到 4 + 5 行 |
| `required` | 2 | 两条轨迹都至少有一项适用规则 |
| `completed` | 2 | 每条轨迹所有适用的已选规则都有结论 |
| `passed` | 1 | 完成且没有阻断异常的只有轨迹 1 |
| `coverageRate` | 1.0 | 完成数 ÷ 应检数 = 2 ÷ 2 = 100% |
| `passRate` | 0.5 | 通过数 ÷ 完成数 = 1 ÷ 2 = 50% |
| `findingCount`、`byRule` | 2，Q02 和 Q03 各 1 | 统计异常明细条数，按规则分组 |
| `states` | 8 个 PASS、2 个 ISSUES | 统计 2 条轨迹 × 5 条规则的状态。8 ÷ 10 不能用作轨迹通过率 |

### 换一个样本试试

`make acceptance` 会把以下报告分别放在验收目录的 `samples/` 下。这里列出默认配置的实测值。

| 合成副本 | 异常明细 | 覆盖率 | 通过率 |
| --- | --- | ---: | ---: |
| `clean` | 0 条 | 100% | 100% |
| `gap` | 2 条，缺号和间隔偏差 | 100% | 50% |
| `duplicate-time` | 3 条，重复时间一次，间隔为 0 和约 0.2 秒各一次偏差 | 100% | 50% |
| `nan-action` | 1 条，动作第二维为 NaN | 100% | 50% |
| `missing-media` | 2 条，共享视频缺失使两条轨迹各触发一次 Q01 | 0% | 无数据 |

最后一行中，Q02～Q04 的六项检查通过，Q05 两项都未完成。没有一条轨迹完成所有适用检查，所以覆盖率为 0 ÷ 2，计算通过率时分母为 0。页面显示“无数据”与“全部不合格”含义不同。

## 如何重现本次检查

`run.json` 保存本次运行的条件。对照另一份报告时，先看输入和参数是否相同。

- `formatVersion` 是报告格式版本号，`runId` 是本次运行的唯一标识。`startedAt` 是开始时间，`elapsedMs` 是耗时毫秒数。`environment` 记录 Java、系统、架构和媒体探测工具。
- `manifest` 是导入清单的绝对路径。`source`、`revision` 标识数据，`fromEpisode`、`toEpisode` 指定原轨迹编号范围，包含起点、不含终点。`fps` 是采样频率。
- `ruleVersion` 标识规则版本。`rules` 数组每项有编号 `id`、版本 `version`、适用条件 `appliesTo`、依赖 `dependencies` 和生效参数 `parameters`。`ruleDigest` 是这些规则定义的摘要。

用同一清单放宽 Q03 的 `toleranceUs` 后再检查一次，就可以读[比较结果](comparison.md)。
