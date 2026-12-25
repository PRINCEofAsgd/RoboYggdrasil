## Why

已有轨迹索引能定位源文件，但尚无法批量判断异常、区分检查未完成和通过，也无法从一个数值问题回到共享视频中的对应画面。研发人员需要可重跑、可复核的本地报告。

## What Changes

- 引入 Q01～Q05、覆盖统计、离线报告与双向差异比较。
- 交付可执行 JAR、Python SDK/CLI、只读 Spring Boot 服务及 React Studio。
- 限于单机本地 PushT 数据。不涉及远程发布、数据修复和模型训练。

## Capabilities

### New Capabilities

- `quality` 规则、报告及比较。
- `local-studio` 本地入口、只读查询和同步复核。

### Modified Capabilities

无。扩展 Connect 的读取方式和 Core 作业类型，保留原有调用和 JSON。

## Impact

新增 Java、Python 和前端构建产物。媒体检测和预览使用本机 FFmpeg 工具，无外部服务和数据库迁移。
