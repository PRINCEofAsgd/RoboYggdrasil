# 导入结果

[数据包总览](README.md) · [PushT 源数据](pusht.md) → **导入结果** → [质检报告](quality-report.md)

导入为每条轨迹建立一份位置清单。想找轨迹 1，先读索引就知道该打开哪个表、读哪几行、播放视频的哪一段。原始的 Parquet 和 MP4 留在源目录，后续读取仍需要它们。

## 从哪里找到

`make demo` 把 `fixtures/pusht/generated/small/gap/` 导入到 `runs/demo.<随机后缀>/input/`。手动导入时，`roboyggdrasil import` 的 `--manifest` 指定清单路径，其父目录是整包输出，必须尚不存在。命令示例见[操作手册](../user.md#小样本质检)。

```text
input/
├── manifest.json    一个对象，记录数据来自哪里、版本是什么
├── index.json       一个数组，每条轨迹一个对象
└── summary.json     一个对象，记录实际行数和导入问题
```

三个文件都是 JSON，可以用文本编辑器格式化查看。清单文件名可自定，另外两个名称固定。三个文件需一起保留。已有报告的 `run.json` 会记录清单绝对路径，移动文件前先考虑旧报告能否找到清单。旧版只有源目录和文件列表的清单可由 Store 读取，按轨迹查询需重新导入。

## 第一步，找到原文件

以 `make demo` 的 `manifest.json` 为例。

| 字段 | 类型 | 读法 |
| --- | --- | --- |
| `sourceRoot` | 字符串 | 本机源目录的绝对路径，末尾是 `fixtures/pusht/generated/small/gap` |
| `files[]` | 对象数组 | 每项有相对路径 `path` 和版本 `version`，例如 `data/chunk-000/file-000.parquet` 和 `demo-gap-v1` |
| `metadata.source`、`metadata.revision` | 字符串 | 数据源名与修订，由导入方指定。本例为 `synthetic` 和 `demo-gap-v1` |
| `metadata.info` | 对象 | 来自 `meta/info.json`，含 `fps=10`、`total_frames=9` 和特征定义等 |
| `metadata.tasks` | 对象 | 用任务编号查名称，键 `"0"` 对应 `Synthetic PushT control` |

把 `sourceRoot` 和 `files[].path` 拼起来，才能打开原文件。`files` 记录导入所引用的文件，也可能包含应当存在但已缺失的媒体。文件是否齐全看 `summary.json`。修订用于标识输入，修改过的副本要使用独立修订。真实文件的 SHA-256 由[样本工具](../../fixtures/pusht/README.md)校验。

## 第二步，查轨迹位置

在 `index.json` 中按 `id.episodeIndex` 找记录。编号从零开始，数组下标不能代替轨迹编号。下面是对 `small/gap` 的实际导入结果，区间包括起点、不包括终点。

| 轨迹 | `declaredLength` | 全局行区间 | 文件内行区间 | `observation.image` 片段（秒） |
| --- | ---: | --- | --- | --- |
| 0 | 4 | [0, 4) | [0, 4) | [0.0, 0.5) |
| 1 | 5 | [4, 9) | [4, 9) | [0.5, 1.0) |

| 字段 | 类型及含义 |
| --- | --- |
| `id` | 对象，由 `source`、`revision` 和整数 `episodeIndex` 共同标识一次演示 |
| `metadata`、`data` | 两个文件引用，分别指向轨迹元数据表和逐帧表，均有 `path`、`version` |
| `tasks`、`taskIndices` | 任务名数组和已解析的整数编号数组，本例为 `["Synthetic PushT control"]` 和 `[0]` |
| `globalStart`、`globalEnd` | 整数，轨迹在全数据集中的起止行 |
| `startRow`、`endRow` | 整数，轨迹在当前数据文件中的起止行。`declaredLength` 是元数据声明的行数 |
| `cameras` | 按相机键查询片段。每段有轨迹标识 `episode`、相机名 `camera` 和视频文件引用 `file` |
| `startSeconds`、`endSeconds` | 片段在源视频里的起止秒数。`startUs`、`endUs` 是对应的整数微秒值。边界不可用时不能据此定位 |

**为什么有两套行号？** 一个大数据集可以拆成多个表文件，每个文件叫一个分片。本例只有一个分片。假设另一个分片从全局行 1000 开始，轨迹的全局区间为 `[1020, 1030)`，减去 1000 后只需读该文件的 `[20, 30)`。

**回到缺帧例子。** 轨迹 1 的首条记录在文件行 4，原帧号为 0，轨迹内时间也是 0。片段的 `startUs=500000`，所以对应原视频 0.5 秒。若用文件行号除以 10 就会得到错误的 0.4 秒。

## 第三步，判断索引能否使用

`input/summary.json` 比较元数据的声明和读取结果。下面是演示数据的完整内容，仅调整了排版。

```json
{
  "declaredEpisodes": 2,
  "actualEpisodes": 2,
  "declaredFrames": 9,
  "actualFrames": 9,
  "shards": {
    "data/chunk-000/file-000.parquet": {
      "globalStart": 0,
      "rows": 9,
      "episodeRows": {"0": 4, "1": 5}
    }
  },
  "problems": []
}
```

- `declared…` 与 `actual…` 是声明和实测的整数计数。`shards` 以文件路径为键，记录全局起点、文件总行数和每条轨迹的行数。实测统计只覆盖成功核对的分片。
- `problems` 是诊断数组。每项含文件路径 `path`、轨迹编号 `episode`、原因 `reason` 和布尔值 `blocksFrames`。例如缺视频副本中，`episode=null` 表示文件级问题，`blocksFrames=false` 表示仍能读状态和动作。行归属冲突则可能阻止读取相关轨迹。

这里 `problems=[]`，因为删行时已把声明总数改为 9，4 + 5 也等于 9。**行数对得上，帧号仍可能不连续。** 检查帧号和时间要继续读[质检报告](quality-report.md)。
