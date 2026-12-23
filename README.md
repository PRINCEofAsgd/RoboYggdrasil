# AI-workflow

这是可直接放入项目根目录的 AI 工作流与文档框架。它保留了从需求讨论、OpenSpec 变更、开发验证、文档同步到发布和局部更新的协作方式，不含应用代码。

## 快速开始

1. 将框架放在项目根目录，已有同名文件时先对照合并。保留原有配置和真实发布版本。
2. 将本页标题、简介和快速开始替换为项目名称、使用场景及启动命令。按[开发指南](docs/development.md)补齐依赖、配置、验证与构建方式。
3. 把 `<…>` 占位和标有“示例”的内容换成项目事实。留言示例用于演示从[产品地图](docs/product.md)到[模块规格](openspec/specs/messages/spec.md)的阅读方式。接入时替换示例能力目录及引用，保留 [变更模板](openspec/templates/change/)。
4. 按[项目约束](openspec/project.md)核对技术栈和架构，运行[规格校验](docs/development.md#openspec)。[VERSION](VERSION) 和[局部更新手册](docs/incremental-deployments/README.md)中的版本仅为示例，不代表已经发布或部署。

开始协作时，可在需求前写「遵循 AGENTS.md 中的规则开展工作」。

## 文档导航

| 目的 | 入口 |
| --- | --- |
| 了解功能 | [产品地图与模块规格](docs/product.md) · [操作手册](docs/user.md) |
| 读代码 | [仓库结构](docs/repository-structure.md) · [架构](docs/architecture.md) · [数据库](docs/database-structure.md) |
| 参与开发 | [贡献指南](CONTRIBUTING.md) · [开发指南](docs/development.md) · [工程规范](docs/engineering.md) |
| AI 协作 | [日常提示词](CONTRIBUTING.md#日常提示词) · [AI 工作入口](AGENTS.md) |
| 工作流程 | [OpenSpec 变更指南](openspec/project.md) · [文档同步](docs/engineering.md#文档同步) · [验证要求](docs/engineering.md#按改动验证) |
| 维护环境 | [部署指南](docs/deployment.md) · [局部更新部署](docs/incremental-deployments/README.md) |
