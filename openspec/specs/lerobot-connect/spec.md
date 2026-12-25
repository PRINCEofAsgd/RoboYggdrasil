# LeRobot 本地数据接入

## Purpose

从[源数据](../../../docs/data/pusht.md)到[导入结果](../../../docs/data/import.md)的示例展示了如何用轨迹编号找到文件行和视频位置。

[LeRobotImporter](../../../java/connect/src/main/java/org/roboyggdrasil/connect/LeRobotImporter.java) 从 PushT 的 info、任务表和轨迹元数据构造清单，按文件换算行区间。[Reconciliation](../../../java/connect/src/main/java/org/roboyggdrasil/connect/Reconciliation.java) 对照物理行和轨迹列，记录每个分片及轨迹的差异。清单、索引和核对结果由 [Store](../local-runtime/spec.md) 一起发布。

[LeRobotDataset](../../../java/connect/src/main/java/org/roboyggdrasil/connect/LeRobotDataset.java) 按轨迹编号重读表格行，以相机键和片段起点换算共享视频中的时间。数据保留在本地文件中，无持久数据库表。参见[系统架构](../../../docs/architecture.md)、[使用示例](../../../docs/user.md)和[独立核对基准](../../../fixtures/pusht/reference.json)。

[Samples](../../../java/connect/src/main/java/org/roboyggdrasil/connect/Samples.java) 按原行序独立读取各列，向[质检模块](../quality/spec.md)提供可读值和不可读原因，保留原有严格读取接口。

## Requirements

### Requirement: 本地导入

系统 SHALL 解析 LeRobot v3.0 采样率、特征、模板、任务和轨迹，保留数据源及修订。

#### Scenario: 元数据不足或文件缺失

- **WHEN** 输入版本未知、无法确定轨迹边界或可定位文件缺失
- **THEN** 前两种情况明确拒绝并说明原因，后一种情况保留预期引用和诊断

### Requirement: 共享分片

系统 SHALL 将全局范围转为文件内左闭右开区间，以实际行数和轨迹列验证，并按文件及轨迹记录差异。

#### Scenario: 非零起点和局部冲突

- **WHEN** 相邻轨迹共用非零起点分片且其中一区间的归属与源表冲突
- **THEN** 禁止读取冲突区间，其他可信区间仍可读取

### Requirement: 帧证据

系统 SHALL 按源物理行返回轨迹、原帧号、秒时间戳、状态、动作和特征定义。

#### Scenario: 异常源序

- **WHEN** 帧号缺失、重复或倒序，向量含非有限值
- **THEN** 返回原行序及原值，不排序帧号、不去重或填补

### Requirement: 片段定位

系统 SHALL 按相机保留源秒值和整数微秒边界，仅在时钟可对齐时返回片段内时间。

#### Scenario: 同速与越界

- **WHEN** 片段为 [12, 17) 秒，局部时间为 0.8 秒或 5 秒
- **THEN** 分别得到 12800000 微秒和无法对齐，缺少映射依据时也无法对齐

### Requirement: 全量核对

系统 SHALL 汇总实际轨迹数、各轨迹行数及总帧数，并与声明逐项核对。

#### Scenario: 固定 PushT 修订

- **WHEN** 导入固定修订并对照独立读取结果
- **THEN** 每条轨迹行数及总量一致，轨迹 0、1 各自首末行、原帧号和视频定位吻合，偏差至多一帧且不会越界
