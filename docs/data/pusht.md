# PushT 数据与样本

[数据包总览](README.md) → **源数据** → [导入结果](import.md)

PushT 的任务是把 T 形物体推到 T 形目标上。一次完整演示叫一条**轨迹**（episode）。演示中每隔一段时间记一次状态、动作和时间，每条这样的记录占表格的一行。摄像机画面另存在视频里。表格记录和视频画面可以分开丢失。

## 数据从哪里来

在仓库根目录按[开发指南](../development.md#构建本地工具)完成 `make setup` 后，选择一组。已有 `expected.json` 时 Make 会复用该组。

| 命令 | `fixtures/pusht/generated/` 下的目录 | `clean/` 内容 |
| --- | --- | --- |
| `make samples` | `small/` | 本地合成 2 条轨迹、10 行，视频为 1 秒 H.264 测试图 |
| `make samples-real` | `real/` | 从 Hugging Face 下载 [lerobot/pusht 固定修订](https://huggingface.co/datasets/lerobot/pusht/tree/7628202a2180972f291ba1bc6723834921e72c19)，206 条轨迹、25,650 行，视频为 AV1 |

[生成器](../../fixtures/pusht/generate.py)用 PyArrow 写表、FFmpeg 制作小样本视频。小样本的数值用于测试，不能据此推断真实推物动作。[source.json](../../fixtures/pusht/source.json) 记录固定修订、数据集卡标注的 MIT 许可、8 个文件的 SHA-256 和前两条轨迹的区间。[reference.json](../../fixtures/pusht/reference.json) 保存独立核对的逐轨迹行数和首末帧位置。已有本地原件时也可按[样本说明](../../fixtures/pusht/README.md)用 `--source` 生成副本。

## 一组样本的目录

`small/` 和 `real/` 各有一份 `clean/`、四个从它独立复制的异常目录和一个 `expected.json`。导入时选其中一个数据目录，例如 `small/gap/`。下面展开 `real/clean/`，其他副本的差异见表后说明。

```text
real/
├── clean/
│   ├── .gitattributes                       上游仓库文件属性
│   ├── README.md                            上游数据集卡和许可信息
│   ├── meta/
│   │   ├── info.json                        整套数据的格式、采样率、数量和路径模板
│   │   ├── stats.json                       数据集级统计
│   │   ├── tasks.parquet                    一行一个任务
│   │   └── episodes/chunk-000/file-000.parquet  一行一条轨迹
│   ├── data/chunk-000/file-000.parquet       一行一次采样
│   └── videos/observation.image/chunk-000/file-000.mp4
├── gap/                                     删除一行
├── duplicate-time/                          改一个时间戳
├── nan-action/                              改一个动作分量
├── missing-media/                           移除共享 MP4，保留元数据
└── expected.json                            生成时的对照信息
```

- 小样本没有上游的 `.gitattributes`、`README.md` 和 `meta/stats.json`。真实样本中已有的训练统计沿用原值，异常副本未重新计算统计。
- `chunk-000` 和 `file-000` 是分块号和文件号，按模板补足三位。`observation.image` 是相机键。多个轨迹可以共用一个文件。相同文件名要看上级目录，`meta/episodes/` 和 `data/` 的表粒度不同。
- `expected.json` 的 `revision` 标识对照版本，`sha256` 按路径保存原件摘要，`controls` 给出前两条轨迹的行范围和视频微秒范围。`cases` 记录各副本的文件、改动位置和预期命中类别。实际检出了几条要读[质检报告](quality-report.md)。

## 从任务找到轨迹和视频

| 文件 | 关键字段与读法 |
| --- | --- |
| `info.json` | `codebase_version` 为 `v3.0`。`fps` 为 10，即每秒 10 次采样。`total_episodes`、`total_frames`、`total_tasks` 为整数计数。`features` 用 `dtype` 和 `shape` 说明类型与维度。`data_path`、`video_path` 给出文件名模板 |
| `tasks.parquet` | `task_index` 是整数编号，`__index_level_0__` 是任务文字。真实数据中编号 0 的任务是把 T 形物体推到目标处 |
| 轨迹表 | `episode_index` 是轨迹编号，`tasks` 是任务名称列表，`length` 是行数。`dataset_from_index` 到 `dataset_to_index` 是全局行范围，包含起点、不包含终点 |
| 轨迹表中的文件位置 | `data/`、`meta/episodes/`、`videos/observation.image/` 各自的 `chunk_index` 和 `file_index` 是整数。视频前缀下的 `from_timestamp` 和 `to_timestamp` 是在共享视频中的起止秒数 |
| `stats.json` 及轨迹表的 `stats/…` 列 | 按特征记录最小值、最大值、均值、标准差和计数。例如真实原件的 `action.count` 为 `[25650]`。统计出的最小、最大值不能直接当作规则允许范围 |

**实测例子**。在 `real/clean` 中，轨迹 1 的全局行区间是 `[161, 279)`，共 118 行。视频片段是 `[16.1, 27.9)` 秒。这条轨迹的帧 8 位于文件行 169，状态约为 `[60.75, 306.02]`，动作为 `[51, 335]`，轨迹内时间约为 0.8 秒。两边时钟同速，首帧时间为 0，所以在共享 MP4 中看 **16.1 + 0.8 = 16.9 秒**。

## 查看逐帧表

在仓库根目录安装好项目依赖并准备小样本后运行。两份表都只打印轨迹 0，时间保留一位小数，便于对照。

```bash
.venv/bin/python - <<'PY'
from pathlib import Path
import pyarrow.parquet as pq

for case in ("clean", "gap"):
    file = Path("fixtures/pusht/generated/small") / case / "data/chunk-000/file-000.parquet"
    print(case, "行号 帧号 秒 状态 动作")
    for row, item in enumerate(pq.read_table(file).to_pylist()):
        if item["episode_index"] == 0:
            print(row, item["frame_index"], round(item["timestamp"], 1),
                  item["observation.state"], item["action"])
PY
```

下面是逐帧表的全部列。示例取自 `real/clean` 的第一行。

| 字段 | 类型 | 含义 | 示例 |
| --- | --- | --- | --- |
| `index` | int64 | 全数据集的记录编号 | 0 |
| `episode_index` | int64 | 属于哪条轨迹 | 0 |
| `frame_index` | int64 | 在本轨迹中的原帧号，下一条轨迹重新从零开始 | 0 |
| `timestamp` | float32 | 轨迹内时间，单位秒 | 0.0 |
| `observation.state` | float32[2] | 采样时记录的两个状态值 | [222, 97] |
| `action` | float32[2] | 该时刻记录的两个动作值 | [233, 71] |
| `task_index` | int64 | 对应任务表中的编号 | 0 |
| `next.reward` | float32 | 数据记录的下一步奖励 | 约 0.1903 |
| `next.done`、`next.success` | 布尔值 | 下一步是否结束、是否成功 | false、false |

### 对照删行前后

下面改看合成小样本。**文件行号**是读表时从零数出来的位置，**帧号**是记录里保留的 `frame_index`。

| 轨迹 0 的帧号 | 时间（秒） | 状态 | 动作 | clean 文件行 | gap 文件行 |
| --- | ---: | --- | --- | ---: | ---: |
| 0 | 0.0 | [0, 0] | [0, 1] | 0 | 0 |
| 1 | 0.1 | [0, 1] | [1, 2] | 1 | 1 |
| **2** | **0.2** | **[0, 2]** | **[2, 3]** | **2** | **已删除** |
| 3 | 0.3 | [0, 3] | [3, 4] | 3 | 2 |
| 4 | 0.4 | [0, 4] | [4, 5] | 4 | 3 |

`gap` 重排了全局 `index`，同步更新总行数、轨迹长度及后续行区间，保留剩余记录的原帧号、原时间和整个视频。因此轨迹 1 的首行从 5 前移到 4，视频仍从 0.5 秒开始。下一步可用[导入索引](import.md)确认这两个位置。
