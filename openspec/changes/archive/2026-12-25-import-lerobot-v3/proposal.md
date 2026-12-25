## Why

共享 Parquet 和视频的 PushT 轨迹需要一份可重读的索引。仅凭原帧号查找会在重复帧和跨轨迹场景下指向错误的物理行，视频也可能跳入前一条轨迹。

## What Changes

- 提供 Java 导入、按轨迹读取、相机片段定位和全量核对。导入记录缺失引用和冲突诊断。
- 范围限于 PushT 使用的 LeRobot v3.0 布局。不实现质检规则、独立执行器或 Studio。

## Capabilities

### New Capabilities

- `lerobot-connect` 从本地源生成来源清单、轨迹索引和数据规模核对结果。

### Modified Capabilities

- 无。以可选元数据扩展本地清单，保留已有读写方式。

## Impact

新增 Connect 与内嵌 Parquet 读取依赖。Core 兼容旧清单，Store 复用路径校验和原子发布。无需外部服务和数据库迁移。
