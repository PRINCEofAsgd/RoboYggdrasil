# 仓库结构

完整文档入口见 [README 的文档导航](../README.md#文档导航)。下图列出框架文件。接入后在相应位置补充实际源码、测试、迁移、脚本和部署目录的职责。

```text
<项目名>/
├── AGENTS.md                 AI 工作入口
├── CONTRIBUTING.md           贡献流程、Git 协作规范和 AI 提示词示例
├── README.md                 启动和文档导航
├── VERSION                   构建和发布版本来源
├── docs/
│   ├── product.md            产品范围、功能状态和模块索引
│   ├── architecture.md       系统边界、关键链路和设计取舍
│   ├── repository-structure.md  目录及重要文件职责
│   ├── database-structure.md  数据表、约束、索引和关系图
│   ├── engineering.md        工程、验证、文档同步和发布规则
│   ├── development.md        开发、测试与构建
│   ├── deployment.md         长期部署方法
│   ├── incremental-deployments/
│   │   ├── README.md         生产基线与局部更新索引
│   │   └── from-V0.1.0_20260101.md  局部更新手册示例
│   └── user.md               使用方法
├── openspec/
│   ├── config.yaml           CLI 规则
│   ├── project.md            项目约束和变更流程
│   ├── specs/
│   │   └── messages/spec.md  模块导读和业务规格示例
│   ├── templates/change/     提案、设计、任务和增量规格模板
│   └── changes/              进行中的变更和 archive/ 归档
├── .env.example              环境变量模板
└── .gitignore / .dockerignore  仓库与镜像构建排除项
```
