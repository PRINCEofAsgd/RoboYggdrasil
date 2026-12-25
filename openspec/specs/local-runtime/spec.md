# 本地运行基础

## Purpose

[Core](../../../java/core/src/main/java/org/roboyggdrasil/core/) 用 `EpisodeId` 关联 `FrameRef` 和 `MediaRef`，用 `FileRef` 记录相对路径和文件版本。`JsonCodec` 负责作业和清单读写。

`SourceManifest` 的可选 `metadata` 供 [Connect](../lerobot-connect/spec.md) 保存数据集、任务和特征信息。旧清单缺少此字段时按空对象读取，写回时省略空对象。

[LocalStore](../../../java/store-local/src/main/java/org/roboyggdrasil/store/local/LocalStore.java) 以清单中的源目录解析文件引用，验证临时目录后发布结果。数据保存在本地文件中，无数据库表。参见[作业协议与发布边界](../../../docs/architecture.md)及 [PushT 对照数据](../../../fixtures/pusht/README.md)。

[作业协议](../../../java/core/src/main/java/org/roboyggdrasil/core/Job.java) 新增 `compare` 请求和 `compared` 结果，关联两份[质检报告](../quality/spec.md)与差异清单，保留已有导入和检查协议。

## Requirements

### Requirement: 可追溯的记录与媒体

系统 SHALL 以数据源、修订和原编号标识轨迹，保留原帧号、时间、物理行、相机和版本化文件引用。

#### Scenario: 两条轨迹共享文件

- **WHEN** 两条相邻轨迹引用同一文件且原帧号重复
- **THEN** 每行仍能独立定位，片段起点可用，终点不属于当前片段

### Requirement: 作业交换

系统 SHALL 支持版本化的导入与质检请求及结果，区分执行失败与数据异常。

#### Scenario: 质检有命中

- **WHEN** 质检成功生成含异常的报告
- **THEN** 结果包含报告位置且标记执行成功

#### Scenario: 无法执行

- **WHEN** 请求无效、格式不支持、输入不可读或输出已存在
- **THEN** 调用方能按错误码区分这四种情况

### Requirement: 本地引用与发布

系统 SHALL 记录相对路径的解析基准，在源目录外隔离缓存与结果，先写独立临时目录并验证完整性。

#### Scenario: 写入被中断或结果冲突

- **WHEN** 写入中断、完整性校验失败或目标已存在
- **THEN** 不发布新结果，原始数据和已有结果保持不变

### Requirement: 可复现对照数据

项目 SHALL 固定 PushT 版本、文件摘要和许可，支持离线制作共享视频的相邻轨迹和独立异常副本。

#### Scenario: 注入异常

- **WHEN** 分别删除中间行、重复时间戳、注入非有限动作、移除视频
- **THEN** 每份副本具有预期定位记录，缺行副本修正行区间并保留原帧号，原件摘要不变
