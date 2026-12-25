# 轨迹质检与报告

## Purpose

文件布局、字段与实测例子见[质检报告](../../../docs/data/quality-report.md)和[比较结果](../../../docs/data/comparison.md)。

[Quality](../../../java/quality/src/main/java/org/roboyggdrasil/quality/Quality.java) 按清单选取轨迹，通过 [Connect](../lerobot-connect/spec.md) 读取原始行。[Q01～Q05](../../../java/quality/src/main/java/org/roboyggdrasil/quality/Rules.java) 按轨迹、源行、字段或相机记录证据。

[Report](../../../java/quality/src/main/java/org/roboyggdrasil/quality/Report.java) 将运行配置、覆盖、异常和汇总发布为本地文件，无数据库表。[Comparison](../../../java/quality/src/main/java/org/roboyggdrasil/quality/Comparison.java) 依据来源修订及检查范围匹配两次结果。参见[质检与报告](../../../docs/architecture.md#质检与报告)。

## Requirements

### Requirement: 规则与范围

系统 SHALL 按指定版本、轨迹范围和规则选择运行，记录生效参数、依赖和来源修订。

#### Scenario: 非法请求

- **WHEN** 版本、阈值、编号或轨迹范围无效
- **THEN** 拒绝请求且不发布报告

### Requirement: 逐条证据

系统 SHALL 检查文件和字段结构、原帧序、时间间隔、逐维数值及按相机的视频覆盖，保留源位置和实测依据。

#### Scenario: 同时存在异常和缺失依赖

- **WHEN** 缺帧导致间隔偏差且视频缺失
- **THEN** 保留 Q01、Q02、Q03 的独立证据，Q04 可执行，Q05 未完成

#### Scenario: 非有限动作与媒体抽查

- **WHEN** 某维动作非有限，视频有已证实的截短
- **THEN** Q04 以类别字符串标注维度，Q05 报告覆盖不足和实际探测位置

### Requirement: 覆盖与比较

系统 SHALL 发布运行信息、四态覆盖、异常和汇总，区分未检查与已消失的异常。

#### Scenario: 分母为零或重跑

- **WHEN** 没有完成的轨迹，或者两次运行有范围和配置差异
- **THEN** 无分母的通过率返回空，比较单列配置和覆盖变化，仅在可比范围匹配新增、消失和持续项
