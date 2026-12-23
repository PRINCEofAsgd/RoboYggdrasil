# AI 工作入口

默认用中文交流、写文档和必要的代码注释。先确认任务范围，再读相关源码与测试。

## 工作边界

- 商讨、分析、技术选型和计划默认只读。用户明确要求实施后再改文件。
- 开始修改前检查 `git status --short` 和相关差异，保留已有工作，不重置无关文件。
- 不提交凭据、令牌原文、数据库导出或真实配置。生产操作、外部发布和破坏性操作需要明确授权。

## 按任务阅读

| 任务 | 入口 |
| --- | --- |
| 初次接手 | [README](README.md)、[产品地图](docs/product.md) |
| 定位实现 | [仓库结构](docs/repository-structure.md)、[系统架构](docs/architecture.md) |
| 改业务 | [项目约束](openspec/project.md)、[对应模块](docs/product.md)、源码与测试 |
| 改表或 SQL | [数据库结构](docs/database-structure.md)、项目迁移文件、[工程规范](docs/engineering.md) |
| 续做变更 | [进行中的变更](openspec/changes/) 下对应提案、任务和增量规格 |
| 创建分支、提交或发起 PR | [贡献指南](CONTRIBUTING.md#分支管理)中的分支、Commit 和 PR 规范 |
| 构建或上线 | [开发](docs/development.md)、[部署](docs/deployment.md)、[局部更新](docs/incremental-deployments/README.md) |

## 工作流程

1. 对照[工程规范](docs/engineering.md)确定受影响的模块、数据和验证范围。
2. 文案、样式、文档和恢复既定行为的小修复直接处理。改变业务行为时先建 OpenSpec 变更，重大方案补设计，见[变更指南](openspec/project.md)。
3. 实现时保留已有接口及数据兼容性，主动说明取舍和风险。完成后对照实际改动和[文档同步表](docs/engineering.md#文档同步)，主动更新所有受影响的文档。无需建立 OpenSpec 变更的任务也执行此检查。
4. [按改动验证](docs/engineering.md#按改动验证)。若使用了 OpenSpec，变更完成后校验、归档并核对主规格，包括模块导读和数据关联。
5. 交付时说明变更、验证结果、跳过或未执行的检查及原因。无需追加工作流水，发布时才升版。
