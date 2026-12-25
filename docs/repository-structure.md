# 仓库结构

完整文档入口见 [README 的文档导航](../README.md#文档导航)。Java 模块按 Maven 约定在 `src/main/java` 放置实现，在 `src/test` 放置测试和固定样例。

```text
RoboYggdrasil/
├── AGENTS.md                   AI 工作入口
├── CONTRIBUTING.md             贡献流程、Git 协作规范和 AI 提示词示例
├── README.md                   启动和文档导航
├── Makefile                    本地环境、构建、演示与验收入口
├── VERSION                     构建和发布版本来源
│
├── java/
│   ├── pom.xml                 多模块构建、JDK 和测试依赖
│   ├── mvnw / mvnw.cmd / .mvn/     Maven Wrapper
│   ├── core/                   数据协议规范
│   ├── store-local/            本地文件读写与存储
│   ├── connect/                数据读取与解析
│   ├── quality/                数据质量检测规则
│   └── local-runner/           程序入口
│
├── python/                     SDK、命令行和子进程测试
├── studio/                     React 复核界面、时间映射与浏览器测试
├── scripts/
│   ├── java-env.sh             为当前 Shell 选择并校验 JDK 25
│   └── verify-local.py         小样本、固定修订与重跑验收
│
├── fixtures/                   基准测试数据，及其生成器、验证工具
│   └── pusht/                  PushT 生成器、固定修订和独立核对基准
│
├── docs/
│   ├── product.md              产品范围、功能状态和模块索引
│   ├── architecture.md         系统边界、关键链路和设计取舍
│   ├── repository-structure.md 目录及重要文件职责
│   ├── database-structure.md   数据表、约束、索引和关系图
│   ├── data/                   数据包目录、字段和读法
│   │   ├── README.md           数据流转与查阅入口
│   │   ├── pusht.md            原始数据和异常副本
│   │   ├── import.md           导入清单、轨迹索引和核对结果
│   │   ├── quality-report.md   质检证据、覆盖与统计
│   │   └── comparison.md       两次质检的差异
│   ├── engineering.md          工程、验证、文档同步和发布规则
│   ├── development.md          开发、测试与构建
│   ├── local-verification.md   本地质检验收基准
│   ├── deployment.md           长期部署方法
│   ├── incremental-deployments/
│   │   ├── README.md           生产基线与局部更新索引
│   │   └── from-V0.1.0_20260101.md     局部更新手册示例
│   └── user.md                 使用方法
│
├── openspec/
│   ├── config.yaml             CLI 规则
│   ├── project.md              项目约束和变更流程
│   ├── specs/
│   │   ├── local-runtime/spec.md   本地运行基础
│   │   ├── lerobot-connect/spec.md  LeRobot 数据接入
│   │   ├── quality/spec.md        质检和报告
│   │   ├── local-studio/spec.md   本地执行和复核
│   │   └── messages/spec.md    模块导读和业务规格示例
│   ├── templates/change/       提案、设计、任务和增量规格模板
│   └── changes/                进行中的变更和 archive/ 归档
│
├── .env.example                环境变量模板
└── .gitignore / .dockerignore  仓库与镜像构建排除项
```
