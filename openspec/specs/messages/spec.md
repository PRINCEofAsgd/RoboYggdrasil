# 留言模块（示例）

## Purpose

本例展示如何在同一份规格中说明模块设计和可验证的业务行为。登录用户可以提交留言并查看自己的记录，服务端从登录身份确定作者。接入项目时替换本示例及产品地图中的链接。

- 数据关联：`users` 提供登录身份，`messages` 通过 `author_id` 关联作者。
- 接口：`POST /api/messages` 提交留言，`GET /api/messages` 查询本人的历史记录。
- 实现：`<表单入口>`、`<留言服务>`、`<数据访问入口>`。
- 参考：[系统架构](../../../docs/architecture.md)、[数据字典](../../../docs/database-structure.md)。

## Requirements

### Requirement: 留言内容

系统 SHALL 允许登录用户提交非空留言，并拒绝只包含空白字符的内容。

#### Scenario: 正常提交

- **GIVEN** 用户已登录
- **WHEN** 用户提交“明天见”
- **THEN** 该用户的留言列表中新增一条“明天见”

#### Scenario: 输入空格

- **GIVEN** 用户已登录
- **WHEN** 用户只输入空格并提交
- **THEN** 页面提示内容不能为空
- **AND** 留言列表保持不变

### Requirement: 查看范围

系统 SHALL 仅向登录用户返回该用户本人的留言。

#### Scenario: 不同用户查看历史

- **GIVEN** 用户甲和用户乙各有一条留言
- **WHEN** 用户甲打开留言列表
- **THEN** 列表只包含用户甲的留言
