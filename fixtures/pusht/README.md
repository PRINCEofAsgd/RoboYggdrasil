# PushT 数据

本目录用于准备机器人轨迹质检所需的测试数据，通过人为注入已知异常，验证后续质检算法能否准确发现并定位问题。

想查看 Parquet 每行的内容、视频和轨迹的对应关系，见 [PushT 数据包读法](../../docs/data/pusht.md)。

## 数据来源

[固定修订](https://huggingface.co/datasets/lerobot/pusht/tree/7628202a2180972f291ba1bc6723834921e72c19) 的 [数据集卡](https://huggingface.co/datasets/lerobot/pusht/blob/7628202a2180972f291ba1bc6723834921e72c19/README.md) 标注 MIT。[source.json](source.json) 记录修订、许可来源、八个文件的 SHA-256 及对照区间。布局以该修订的 [meta/info.json](https://huggingface.co/datasets/lerobot/pusht/blob/7628202a2180972f291ba1bc6723834921e72c19/meta/info.json) 为准，使用 LeRobot v3.0。仓库只跟踪工具和校验信息。

## 数据生成与测试

在本目录使用 Python 3.11+，安装 [PyArrow](requirements.txt) 和带 libx264、ffprobe 的 FFmpeg。Java 构建无需这套环境。首次安装依赖后，默认生成和测试均可断网执行。

```bash
python3 -m venv .venv
. .venv/bin/activate
python -m pip install -r requirements.txt
python generate.py generated/small
python -m unittest -v
```

需要真实数据时可从 Hugging Face 获取固定修订，或使用已有目录。每次生成都要选一个新目录。

```bash
python generate.py generated/real --download
python generate.py generated/replay --source generated/real/clean
PUSHT_SOURCE=generated/real/clean python -m unittest -v
```

`--source` 只读取清单内文件，拒绝摘要不符的输入。工具复制文件后在独立副本上注入异常，复核原件和 `clean/` 的摘要，最后发布整组目录。各组的 `expected.json` 包含原件摘要、对照范围、修改位置和预期命中。规则编号供后续质检回归使用，本工具只验证数据变化。

## 数据对照策略

每组两条对照轨迹共享 `data/chunk-000/file-000.parquet` 和 `videos/observation.image/chunk-000/file-000.mp4`。行号和维度从零开始，区间均左闭右开。

| 样本 | 轨迹 0 行 / 视频秒 | 轨迹 1 行 / 视频秒 |
| --- | --- | --- |
| PushT（206 条、25,650 帧） | [0, 161) / [0, 16.1) | [161, 279) / [16.1, 27.9) |
| 离线小样本（2 条、10 帧） | [0, 5) / [0, 0.5) | [5, 10) / [0.5, 1) |

小样本保留特征、任务表、轨迹和分片路径布局，视频为 96×96、10 fps 的 H.264 测试图，省略训练统计。真实样本使用 AV1。异常副本保留已有训练统计，不将其用于验收。

| 副本 | 操作 | 预期 |
| --- | --- | --- |
| `gap` | 删除轨迹 0 原帧 2，更新全局索引、总行数、长度与后续行区间，保留帧号、时间、视频 | Q02 在行 1、2 看到帧 1、3，Q03 看到约 0.2 秒间隔 |
| `duplicate-time` | 第 2 行时间改为第 1 行时间 | Q03 检出重复，下一间隔约 0.2 秒 |
| `nan-action` | 轨迹 1 帧 2 的 `action[1]` 置 NaN | Q04 定位到真实样本行 163 或小样本行 7 |
| `missing-media` | 移除共享 MP4，保留全部引用 | Q01 报缺失，所有依赖该视频的 Q05 未完成 |

## 独立核对基准

[reference.py](reference.py) 校验固定修订的文件摘要，以 PyArrow 从物理行重新计数，再用 ffprobe 读取 AV1 解码帧的显示时间。结果保存在 [reference.json](reference.json)。数组 `rowsByEpisodeIndex` 按原轨迹编号从零开始，`edges` 保存相邻轨迹的首末行、帧号、原时间和视频画面时间。复核时在本目录执行以下命令。

```bash
python reference.py generated/real/clean > generated/reference-check.json
diff -u reference.json generated/reference-check.json
```

基准包含 206 条轨迹、25,650 帧。第 0、1 条轨迹首末帧在共享视频的 0、16.0、16.1 和 27.8 秒。参见 [Java 接入回归](../../docs/development.md#接入回归)。
