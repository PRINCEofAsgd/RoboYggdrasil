# 数据包导读

在 Studio 看到 **2 条轨迹、9 帧、2 条异常、通过率 50%**，先找出缺的那一行。这个例子里，两条异常都指向同一次删行。

| 想知道什么 | 看哪份说明 | 最先打开 |
| --- | --- | --- |
| 原始记录长什么样，哪一行不见了？ | [PushT 数据与样本](pusht.md) | `meta/info.json` 和逐帧 Parquet 表 |
| 一个视频里有多条演示，怎么找到其中一条？ | [导入结果](import.md) | `input/index.json` |
| 为什么导入没报错，质检却发现问题？ | [质检报告](quality-report.md) | `report/findings.jsonl` |
| 改了时间容差后，消失的是哪条异常？ | [比较结果](comparison.md) | 比较命令的 JSON 输出 |

## 从一次演示找到全部文件

先按[开发指南](../development.md#构建本地工具)完成 `make setup`。在仓库根目录运行 `make demo`，会生成或复用小样本，导入 `small/gap`，执行质检并打开 Studio。按 Ctrl+C 结束服务后仍可查看文件。每次运行的目录名都不同，下面的 `<随机后缀>` 用你的实际目录名替换。

```text
fixtures/pusht/generated/small/
├── clean/                    原始对照，10 条采样记录
├── gap/                      本次输入，删掉 1 条后剩 9 条
├── duplicate-time/           另一个副本，时间重复
├── nan-action/               另一个副本，动作值无效
├── missing-media/            另一个副本，视频缺失
└── expected.json             制作样本时记录的改动与预期

runs/demo.<随机后缀>/
├── input/                    导入结果，记录如何找到源数据
│   ├── manifest.json
│   ├── index.json
│   └── summary.json          声明的数量和实际数量是否对得上
├── report/                   质检结果
│   ├── run.json
│   ├── coverage.json
│   ├── findings.jsonl
│   ├── summary.json          有几条轨迹通过、几条异常
│   └── complete.json
└── .cache/preview-<随机后缀>/  Studio 按需生成，可有多个
    ├── clip.mp4              当前轨迹的 H.264 预览
    └── mapping.json          预览时间与原视频时间的对应关系
```

**从界面反查源数据**。在“异常明细”点 Q02，注意播放器下方的“帧 3 · 行 2”。按下面的顺序查文件，无需阅读 Java 代码。

1. `report/findings.jsonl` 中的 Q02 记录给出 `episode=0`、`row=2`、`frame=3`。行号从零开始，所以这是文件中的第三条记录。
2. `report/run.json` 的 `manifest` 指向本次导入的清单。清单里的 `sourceRoot` 加上异常记录的 `path` 就是源 Parquet 文件路径。
3. 回到表中看行 1 和行 2。帧号从 1 跳到 3，时间从 0.1 秒跳到 0.3 秒。对照 `clean`，能找到中间原本存在的帧 2。
4. 回到 Studio，点“上一帧”再点“下一帧”，观察相同的跳跃。两个按钮沿表格记录移动。视频本身仍保留 0.2 秒的画面。

## 有哪些查看方式

- **JSON** 是带字段名的文本。用编辑器打开，或在仓库根目录执行 `python3 -m json.tool fixtures/pusht/generated/small/gap/meta/info.json` 格式化查看。
- **JSONL** 每行各是一条 JSON 记录。直接看某一行即可，零条异常时文件为空。
- **Parquet** 是二进制表格。用 [PyArrow 读表示例](pusht.md#查看逐帧表)打印数据。**MP4** 用播放器打开，或在 Studio 中对照曲线复核。

`make demo` 只做一次质检。想看全部副本和两次运行的差异，运行 `make acceptance`，打开终端打印目录下的 `samples/changes.json`。详见[验收目录与比较结果](comparison.md)。

预览只用于播放。以轨迹 1 为例，`mapping.json` 中的 `source.startUs` 是 500,000 微秒，预览范围 `[previewStartUs, previewEndUs)` 为 [0, 500000)，`rate=1` 表示同速。预览播放到 0.2 秒时，原视频已经到了 0.7 秒。缓存可以重新生成。

源目录、导入文件、报告通过路径关联。保留原目录和文件才能从报告回放，单独复制报告不能带走视频。这里的路径都是相对于仓库根目录的示例，实际清单和运行记录中还会保存本机绝对路径。
