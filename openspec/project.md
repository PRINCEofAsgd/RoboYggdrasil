# 项目与变更指南

RoboYggdrasil 为机器人研发团队提供演示轨迹的本地处理基础。由[产品地图](../docs/product.md)进入各模块。当前行为以 `specs/<能力>/spec.md` 描述，计划中的变化单独写在 `changes/`。

## 约束

- 沿用[工程规范](../docs/engineering.md)中的 Java 版本、模块依赖和源数据保护约定。
- 按[系统架构](../docs/architecture.md)核对作业协议、引用解析、报告比较和只读复核边界。
- `Purpose` 写给阅读代码的人，说明原理、数据关联、必要接口和源码入口。`Requirements` 只写可观察行为。表字段链接到[数据库结构](../docs/database-structure.md)，数据文件链接到[数据包总览](../docs/data/README.md)中的对应说明。
- 变更涉及数据包时，在任务中写明受影响的包、说明路径和验证样本。按[数据包文档规范](../docs/engineering.md#数据包文档)同步并核对后再归档。

## 选择工作量

| 任务 | 交付物 |
| --- | --- |
| 文案、样式、文档、恢复已有行为的简单修复 | 直接修改和验证 |
| 新功能、业务规则或接口行为变化 | proposal、tasks、受影响能力的增量规格 |
| 鉴权重构、重大数据或部署变化 | 再写 design，说明可选方案、兼容性、上线顺序与回退 |

## 使用变更目录

在仓库根目录运行，CLI 获取方式见[开发指南](../docs/development.md)。模板放在[模板目录](templates/change/)，不会进入活动变更列表。

```bash
openspec list
openspec list --specs
openspec new change <change-name>
```

1. 用小写短横线命名。保留 CLI 创建的元数据，从模板复制所需文件，替换示例；`specs/example/spec.md` 按能力改名。已有能力使用现有路径。
2. 新增、修改、删除分别使用 `ADDED`、`MODIFIED`、`REMOVED Requirements`。修改时给出整条要求和保留的全部场景。新增能力在增量中提供 `## Purpose`。
3. 仅改基础设施且完全没有规格变化的正式提案，在变更的 `.openspec.yaml` 中注明 `skip_specs: true` 并说明原因。不要虚构业务要求。
4. 实现前核对范围，按任务执行并记录验证结果。在变更目录外维护产品状态和持久文档。
5. 完成后先运行 `openspec validate <change-name> --strict`。确认任务完成，再执行 `openspec archive <change-name>`。
6. 核对合并结果。已有主规格的 `Purpose` 需要直接同步，尤其是关联表和实现入口。执行 `openspec validate --all --strict` 并检查 Git 差异。归档与发布、部署独立。
