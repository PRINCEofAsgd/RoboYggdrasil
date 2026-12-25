# 操作手册

可用命令行或 Python SDK 执行本地导入、质检和比较。只在复核时启动 Studio。

第一次打开 Studio，建议跟着[缺帧样本导读](data/README.md)查找源文件，按[报告说明](data/quality-report.md)复算页面上的覆盖率和通过率。

## 准备数据

在仓库根目录执行 `make setup` 安装工具。只想体验缺帧复核时直接运行 `make demo`。手动执行下文的 CLI、Python 或 JAR 示例前，在每个新终端按[开发指南](development.md#手动运行原始命令)加载 JDK 25、虚拟环境和 JAR 路径。

按[样本说明](../fixtures/pusht/README.md)生成固定修订或离线小样本。导入期间和后续读取时请保持源目录不变，修改过的副本使用独立修订标识。

## 小样本质检

在仓库根目录执行。以下使用 2 条轨迹共享视频的缺帧副本。如果已生成 `generated/demo`，跳过第一行。每次导入或检查使用新的目标目录，工作区和源目录不能相互嵌套。

```bash
python fixtures/pusht/generate.py fixtures/pusht/generated/demo
roboyggdrasil import fixtures/pusht/generated/demo/gap --manifest runs/demo-input/manifest.json --source synthetic --revision demo-gap-v1
roboyggdrasil quality check runs/demo-input/manifest.json --output runs/demo-report
roboyggdrasil quality check runs/demo-input/manifest.json --output runs/demo-relaxed --tolerance-us 120000
roboyggdrasil quality compare runs/demo-report runs/demo-relaxed
roboyggdrasil inspect runs/demo-relaxed --previous runs/demo-report
```

默认版本为 `v1`，执行 Q01～Q05，Q03 容差为 1,000 微秒。使用 `--from-episode 0 --to-episode 1 --rules Q02,Q03` 仅检查第 0 条轨迹的帧号与时间。区间左闭右开。所有已选且适用的规则都是必检项。Q03 间隔偏差为警告，其余问题为阻断。检出异常也可成功生成报告，未完成项请单独查看。

默认示例共 9 帧，覆盖率 100%，通过率 50%。在第 0 条轨迹，行 1、2 的原帧号从 1 跳至 3，触发 Q02 和 Q03。放宽容差后，Q03 警告消失，Q02 缺口持续。比较时前一个目录是基线。不同源或修订不能比较。未检查的证据不计为已消失。

## 查看 Studio

- `inspect` 启动只读服务并打开浏览器。使用 `--no-browser` 仅打印本机地址。退出时在终端按 Ctrl+C，关闭标签页不会自动结束进程。
- 选择轨迹、规则和严重性，点击异常跳到源行。曲线标出异常维度或缺口两端，拖动曲线或滑块可逐帧复核。返回列表保留筛选和页码。无异常时也可选择轨迹播放。
- 目标时间和实际画面时间均指向原视频。原时间戳损坏时会提示近似定位或无法对齐。视频缺失或转码失败仍可复核证据与曲线。
- “检查覆盖”可筛选未完成项和查看探测点。“运行差异”在指定 `--previous` 时显示。报告字段和统计口径见[系统架构](architecture.md#质检与报告)。

## Python 与 JAR

```python
import roboyggdrasil as robo

manifest = robo.import_dataset("fixtures/pusht/generated/demo/gap", "runs/sdk-input/manifest.json",
                               source="synthetic", revision="demo-gap-v1")
report = robo.check(manifest, "runs/sdk-check", rules=["Q02", "Q03"])
print(report.directory, report.summary)
print(robo.compare(report.directory, report.directory))
```

执行器也可以直接接收[请求文件](../java/core/src/test/resources/jobs/)。在请求中填入实际路径，导入时另传源和修订。成功的 JSON 结果写入标准输出，退出码为 0。作业失败时输出失败 JSON，诊断写入标准错误，退出码为 2。

```bash
java --enable-native-access=ALL-UNNAMED -jar "$ROBOYGGDRASIL_JAR" import.json synthetic demo-gap-v1
java --enable-native-access=ALL-UNNAMED -jar "$ROBOYGGDRASIL_JAR" check.json
java --enable-native-access=ALL-UNNAMED -jar "$ROBOYGGDRASIL_JAR" compare.json
java --enable-native-access=ALL-UNNAMED -jar "$ROBOYGGDRASIL_JAR" inspect runs/demo-report
```

## 常见问题

| 现象 | 处理 |
| --- | --- |
| 找不到 Java 或 JAR | 检查 JDK 25、JAVA_HOME 和 ROBOYGGDRASIL_JAR，确认先构建前端再打包 |
| OUTPUT_CONFLICT | 更换输出目录，保留已有结果 |
| 报告未完成或损坏 | 确认四份报告及 complete.json 同时存在，重新生成损坏的报告。保留清单和源目录以供回放 |
| Q05 未完成 | 检查源文件、ffprobe 和解码器。零完成时通过率显示无数据 |
| 预览不可用 | 检查 FFmpeg、libx264、浏览器 H.264 支持和工作区写权限。为限制共享文件访问，Studio 对所有片段按需转码 |

## 在 Java 中导入并重读

下面的代码用于依赖 `connect` 的 Java 应用，工作目录为仓库根目录。示例使用固定修订的原始数据，修订值来自 [source.json](../fixtures/pusht/source.json)。导入器使用调用方提供的修订，实际文件摘要由样本工具或回归测试校验。

```java
import java.nio.file.Path;
import org.roboyggdrasil.connect.LeRobotDataset;
import org.roboyggdrasil.connect.LeRobotImporter;
import org.roboyggdrasil.core.Job;

void main() throws Exception {
    var request = new Job.Import(1, "fixtures/pusht/generated/real/clean",
            "java/connect/target/runs/first/manifest.json");
    var result = LeRobotImporter.run(request, "lerobot/pusht",
            "7628202a2180972f291ba1bc6723834921e72c19");
    var dataset = LeRobotDataset.open(Path.of(result.manifest()));
    System.out.println(dataset.summary().problems());

    var frames = dataset.frames(1);
    var frame = frames.get(8);
    var clip = dataset.episodes().get(1L).cameras().get("observation.image");
    var position = clip.locate(frame.ref().timestampSeconds(),
            frames.getFirst().ref().timestampSeconds(), true);
    System.out.println(frame.ref());
    System.out.println(position);
}
```

此例中第 1 条轨迹从物理行 161 和视频第 16.1 秒开始，帧 8 位于行 169，映射到文件第 16.9 秒。只有确认时钟同速时才传 `true`。空的 `OptionalLong` 表示无法对齐，不能直接跳到视频开头。

## 查看导入结果

- 示例的 `runs/` 是与源目录互不嵌套的工作区，`first/` 为一次导入独占的目录，必须尚不存在。换一个目录名可保留之前的结果。
- 清单、`index.json`、`summary.json` 必须保存在一起。再次使用时直接调用 `LeRobotDataset.open`。普通 Core 清单需从源目录重新导入才能获得轨迹索引。
- 先查看 `summary().problems()`。标记 `blocksFrames` 的冲突会阻止对应轨迹读取。缺少视频时仍可查看帧的状态与动作，媒体引用只表示预期文件位置。
- 字段约定见[系统架构](architecture.md)，作业样例见[导入请求](../java/core/src/test/resources/jobs/import.json)和[质检请求](../java/core/src/test/resources/jobs/check.json)。
