## Why

接入和质检需要共享可回溯的行、视频位置和执行结果。当前仓库没有可验证这些约定的工程和固定输入。若直接使用帧号索引，重复帧会丢失，跨轨迹共享的视频也容易定位到错误的片段。

## What Changes

- 建立 Java Core、本地文件 Store、版本化 JSON 样例与 PushT 对照数据制作工具。
- 覆盖共享文件、异常数据、写入失败及冲突。不实现 LeRobot 导入器、质检引擎、命令行或界面。

## Capabilities

### New Capabilities

- `local-runtime` 管理本地数据定位、作业协议、结果发布和回归样本。

### Modified Capabilities

无。

## Impact

新增 Maven 构建和开发期样本工具。无需服务、数据库迁移或生产配置。
