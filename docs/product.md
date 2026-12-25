# 产品地图

RoboYggdrasil 面向需要筛查和复核机器人演示轨迹的研发团队。当前 M1.4 支持从 PushT 导入到质检和复核，首版目标见 [README](../README.md)。

| 模块 | 已提供的能力 | 状态 |
| --- | --- | --- |
| [Core](../openspec/specs/local-runtime/spec.md) | 标识轨迹、物理行和视频片段，读写导入与质检作业 JSON | 可用 |
| [Store Local](../openspec/specs/local-runtime/spec.md) | 按源目录引用输入，隔离缓存和输出，校验后发布结果目录 | 可用 |
| [Connect](../openspec/specs/lerobot-connect/spec.md) | 导入 PushT 的 LeRobot v3.0 布局，按索引读取原行，换算视频位置并核对规模 | Java 库可用 |
| [Quality](../openspec/specs/quality/spec.md) | Q01～Q05、覆盖统计、异常证据、重跑比较 | 可用 |
| [本地执行器与 Studio](../openspec/specs/local-studio/spec.md) | 可执行 JAR、Python SDK/CLI、只读复核、视频和曲线联动 | 可用 |
| [PushT 样本](../fixtures/pusht/README.md) | 固定修订与离线小样本，生成四类独立异常副本 | 开发测试可用 |

## 使用边界

支持固定频率、同速时钟的 PushT 数据。只读复核不修改源数据，媒体探测只对抽查位置作结论。暂不提供远程多用户服务、自动修复或训练集导出。见[操作手册](user.md)。
