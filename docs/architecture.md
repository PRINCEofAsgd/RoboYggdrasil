# 系统架构

各阶段落盘的目录、字段和跨文件示例见[数据包说明](data/README.md)。

## 本地模块

```mermaid
flowchart LR
    Python[Python SDK / CLI] --> Runner[local-runner]
    Runner --> Quality[quality]
    Runner --> Connect
    Quality --> Connect
    Quality --> Store
    Quality -->|媒体探测| Probe[ffprobe]
    React[React Studio] -->|回环只读| Runner
    Runner -->|片段预览| Preview[ffmpeg]
    Connect[connect] --> Store
    Connect --> Core
    Connect -->|内嵌 DuckDB 读取 Parquet| Input
    Store[store-local] -->|依赖| Core[core]
    Store -->|只读引用| Input[源目录]
    Store --> Cache[工作区 .cache]
    Store --> Stage[独立临时目录]
    Stage -->|校验后原子移动| Result[清单或报告目录]
```

[Core](../java/core/src/main/java/org/roboyggdrasil/core/) 只定义值对象和 JSON 格式。[LocalStore](../java/store-local/src/main/java/org/roboyggdrasil/store/local/LocalStore.java) 操作本机文件。[Connect](../java/connect/src/main/java/org/roboyggdrasil/connect/) 使用 DuckDB JDBC 的内存连接直接读取本地 Parquet，无需外部服务或持久化数据库。[样本工具](../fixtures/pusht/README.md) 独立运行。

## 数据关联

- `EpisodeId` 由数据源、修订、原轨迹编号构成。`FrameRef` 关联轨迹、文件、文件内零基行号以及原帧号和原时间（秒）。即使帧号和时间重复，物理行仍可区分。
- `MediaRef` 通过同一个轨迹标识关联相机、版本化文件和文件内微秒区间 `[startUs, endUs)`。相邻片段共享边界时，边界时刻归后一个片段。
- `SourceManifest` 保存源目录绝对路径 `sourceRoot` 和 `files`。每个 `FileRef` 保存相对路径 `path` 和文件版本 `version`。旧清单可单独移动，Connect 的清单和配套文件需整体移动，源目录搬迁则需更新解析基准。缺失媒体仍可保留预期路径。

## LeRobot v3.0 导入

调用方指定数据源和不可变修订。Connect 从 `meta/info.json` 读取采样率、特征和路径模板，按 `meta/tasks.parquet` 中的任务名关联编号。遍历 `meta/episodes/` 下的 Parquet 元数据，再解析数据与各相机的分片路径。只支持 PushT 的模板占位符 `{chunk_index:03d}`、`{file_index:03d}`、`{video_key}`。未知版本和无法确定的轨迹边界拒绝发布。

| 同一次发布的文件 | 内容 |
| --- | --- |
| 请求指定的清单 | 原有根目录和文件引用，另含可选 `metadata`，保存源标识、修订、原始 info 和任务表。无此字段的旧清单仍可用 Store 打开 |
| `index.json` | 每条轨迹的任务名、已解析任务编号、元数据及数据文件引用、声明长度、全局与文件内行区间、按相机记录的片段 |
| `summary.json` | 声明值与实测值、按分片及轨迹统计的行数、带路径和轨迹号的诊断及是否阻止读取 |

同一数据文件的全局基准取其最小 `dataset_from_index`，从全局起止值分别减去基准，得到文件内区间。导入按文件物理行核对 `episode_index` 和行数。缺失文件保留引用，缺少视频和任务表不会阻止表格读取。分片缺失、行数或归属冲突时，受影响的轨迹停止读取，其他可信区间仍可用。汇总中的实际计数仅覆盖成功核对的分片，需联同诊断查看。

读取只按文件行号排列，再次核对轨迹编号和区间完整性，保留重复、倒序、缺口和非有限数值。相机片段同时保存原始秒值及微秒边界。同速时，文件时间等于片段起点加上当前时间戳与轨迹时间原点之差。无法对齐或越界时返回空，缺失媒体的预期时间不能证明视频可播放。

## 作业协议

[固定 JSON 样例](../java/core/src/test/resources/jobs/) 使用整数 `formatVersion: 1`。由 `JsonCodec` 严格解析，必填字段、未知字段、重复键、类型和版本都要检查。

| 方向 | 标识 | 内容 |
| --- | --- | --- |
| 请求 | `type=import` | 源目录和输出清单路径 |
| 请求 | `type=check` | 清单路径、原轨迹范围 `[fromEpisode, toEpisode)`、规则版本、参数对象和报告目录 |
| 请求 | `type=compare` | 同一来源修订的 `previous` 和 `current` 报告目录 |
| 成功 | `status=compared` | `differences` 保存差异数组、配置与覆盖变化 |
| 成功 | `status=imported` / `checked` | 返回清单路径或报告目录及异常数。发现异常仍可成功 |
| 失败 | `status=failed` | `JobException.result()` 返回错误码与说明，不序列化异常栈 |

`INVALID_REQUEST` 表示无效请求，`UNSUPPORTED_FORMAT` 表示不支持的格式版本。存储分别用 `INPUT_UNREADABLE`、`OUTPUT_CONFLICT`、`OUTPUT_INVALID`、`OUTPUT_IO` 表示输入不可读、目标已存在、结果不完整和写入故障。

## 发布与失败恢复

源目录和工作区互不嵌套。清单引用不能穿过符号链接。每次发布使用独立 `.pending-*` 目录，写入方仅在其中写入并关闭文件。Store 检查必需文件存在、非空且位于临时目录内，拒绝符号链接。业务内容由写入方校验。发布前再次检查目标，用同一文件系统的原子移动发布整个目录。文件系统不支持原子移动时返回错误。

同名作业只有一个能发布非空结果。工作区由本地作业专用，外部进程不应在发布期间替换目录或链接。普通失败清理临时目录；进程被强制终止时，残留的临时目录不可作为结果使用。

## 质检与报告

[Quality](../java/quality/src/main/java/org/roboyggdrasil/quality/Quality.java) 校验版本、参数和半开范围后按原轨迹编号执行。Connect 的 `Samples.read` 仍要求物理归属可信，但分别读取各列的 JDBC 类型和可用值。动作向量损坏时，状态和时间列仍可提供证据。`frames` 保留严格读法。

| 规则 | 依据和定位 |
| --- | --- |
| Q01 | 逐轨迹核对所依赖文件、特征列、类型及状态与动作向量形状。结构问题给出相对路径、字段、期望与实测 |
| Q02 | 比较轨迹内相邻源行的帧号，区分缺口、重复和倒序，保留两侧行和帧 |
| Q03 | 非有限时间单独记录，仅对有限相邻时间计算差。非正差为阻断，偏离 `1/fps` 超过容差为警告，可同时命中 |
| Q04 | 逐维检查状态与动作。非有限值以字符串记录，只按特征明确声明的 min/max 检查上下界 |
| Q05 | 按相机比较片段、末采样点加一帧的覆盖及视频时长。ffprobe 读取解码时间并按文件复用，记录片段首末目标与实际点。缺失或无法解码标为未完成，证实截短时保留异常 |

报告由 Store 整体发布。每次运行使用独立目录，读取时校验 `complete.json` 中四份文件的 SHA-256 和汇总一致性。摘要用于发现损坏，限打开可信报告。

| 文件 | 内容 |
| --- | --- |
| `run.json` | 运行编号、时间、环境、清单绝对路径、来源修订、轨迹范围、规则版本和生效配置摘要 |
| `coverage.json` | 轨迹与规则的四态结果、原因和媒体探测位置 |
| `findings.jsonl` | 每行一条证据。含来源、修订、轨迹、文件、源行、原帧、规则与版本、严重性、类型、字段、维度或相机。无异常时为空文件 |
| `summary.json` | 选中轨迹数、实际读取帧数、应检数、完成数、通过数、覆盖率、通过率、分规则异常数和状态计数 |

状态为 PASS、ISSUES、INCOMPLETE、NOT_APPLICABLE。未完成可保留已经得到的异常。至少一项适用的轨迹计入应检，所有适用的已选规则都有结论才完成。完成且没有 ERROR 的轨迹通过。覆盖率为完成数除以应检数，通过率为通过数除以完成数，零分母返回 null。状态计数的单位是轨迹与规则组合。

[比较器](../java/quality/src/main/java/org/roboyggdrasil/quality/Comparison.java) 先核对来源及修订，仅匹配两边都有结论的轨迹和规则。以文件、行及前行、轨迹、规则编号、异常类型、字段、维度和相机组成匹配键。结果分别为 added、resolved、persistent、incomparable、configurationChanges、coverageChanges。配置变化包含版本和参数。未检查的证据进入不可比集合。

## 本地复核边界

Python SDK 用临时 JSON 文件和参数列表调用 JAR。只有 inspect 启动 Spring Boot，地址固定为 `127.0.0.1`，端口动态分配。页面与 API 同源，从当前报告的覆盖范围和清单解析资源，只读访问。基线只用于比较。以下接口均为 GET。

| 路径 | 返回 |
| --- | --- |
| `/api/report` | 运行、汇总、覆盖和可选轨迹 |
| `/api/comparison` | 与指定基线的差异，无基线返回 404 |
| `/api/findings` | 按 episode、rule、severity 组合筛选，page 从 1 开始，size 为 1～100 |
| `/api/episodes/{id}` | 索引、状态、动作、时间和物理行 |
| `/api/episodes/{id}/media/{camera}` | 指定片段的独立 H.264 预览。可选 atUs 为原视频绝对微秒时间，越界返回 416 |

预览按需写入报告工作区的 `.cache/preview-*/`，`mapping.json` 将预览零点映射至源片段起点。浏览器只收到选定片段。切换轨迹时释放旧媒体，播放与曲线用局部时间同步。采样时间损坏时仅对从零开始、严格递增的原帧序按固定频率近似映射。媒体不可用时仍展示行号、证据和可用数值。
