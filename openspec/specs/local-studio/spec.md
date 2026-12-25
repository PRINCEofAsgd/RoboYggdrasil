# 本地执行与复核

## Purpose

从界面上的异常反查本地文件和视频时间，见[数据包导读](../../../docs/data/README.md)。

[Python SDK 和 CLI](../../../python/roboyggdrasil/) 调用 [Java 本地执行器](../../../java/local-runner/src/main/java/org/roboyggdrasil/runner/Main.java) 导入数据、执行检查、比较[质检报告](../quality/spec.md)。打开报告时启动[只读服务](../../../java/local-runner/src/main/java/org/roboyggdrasil/runner/Studio.java)。

[React 界面](../../../studio/src/app.jsx) 按报告中的轨迹和源行查询曲线，按清单中的相机和片段查询[预览与时间映射](../../../java/local-runner/src/main/java/org/roboyggdrasil/runner/Previews.java)。缓存与报告分开存放，无数据库表。参见[本地复核边界](../../../docs/architecture.md#本地复核边界)和[操作说明](../../../docs/user.md)。

## Requirements

### Requirement: 本地入口

系统 SHALL 通过可执行 JAR 和 Python SDK/CLI 导入、检查、比较并打开完整报告。

#### Scenario: 检出异常与执行失败

- **WHEN** 检出异常或请求无效
- **THEN** 前者成功返回报告和统计，后者非零退出，未发布完整的报告不能打开

### Requirement: 只读查询

服务 SHALL 只在回环地址提供所选报告的汇总、差异、筛选分页、曲线与片段查询。

#### Scenario: 访问范围之外

- **WHEN** 请求未知轨迹、任意文件路径或越界视频位置
- **THEN** 拒绝读取，退出复核时释放端口

### Requirement: 同步复核

Studio SHALL 组合筛选并保留返回位置，按源行、字段或相机展示证据，联动播放与曲线。

#### Scenario: 共享视频和损坏时间

- **WHEN** 在相邻轨迹之间切换或点击异常
- **THEN** 清除旧状态，按片段偏移显示目标和实际时间，片尾停播，缺少可靠时钟时提示近似或无法定位

#### Scenario: 播放条件不足

- **WHEN** 原编码不兼容、视频缺失或预览失败
- **THEN** 按需生成独立预览和映射，失败时保留数值、证据及具体原因，报告结论不变
