# 数据库结构

M1 本地流程没有持久化数据库表或迁移。报告、覆盖和预览映射均使用文件。Connect 通过内存连接读取本地 Parquet，文件关联见[系统架构](architecture.md#数据关联)。

以下为留言模块的 MySQL 示例。接入时按项目迁移文件核对当前结构，补充实际数据库版本、字符集及时间约定。

## 数据表关系

```mermaid
erDiagram
    users ||--o{ messages : "撰写"
```

## 字段约定

示例使用 InnoDB、utf8mb4，时间统一为 UTC。字段、默认值和约束以实际迁移文件为准。

## `users`

| 字段 | 类型 | NULL | 默认值或自动行为 | 说明 |
| --- | --- | --- | --- | --- |
| `id` | `BIGINT UNSIGNED` | 否 | `AUTO_INCREMENT` | 用户主键 |
| `username` | `VARCHAR(64)` | 否 | 无 | 用户名 |

约束为 `PRIMARY KEY(id)` 和 `UNIQUE KEY uk_users_username(username)`。

## `messages`

| 字段 | 类型 | NULL | 默认值或自动行为 | 说明 |
| --- | --- | --- | --- | --- |
| `id` | `BIGINT UNSIGNED` | 否 | `AUTO_INCREMENT` | 留言主键 |
| `author_id` | `BIGINT UNSIGNED` | 否 | 无 | 作者 |
| `body` | `TEXT` | 否 | 无 | 留言正文 |
| `created_at` | `TIMESTAMP` | 否 | `CURRENT_TIMESTAMP` | 提交时间 |

- 主键为 `PRIMARY KEY(id)`。
- 外键 `fk_messages_author` 将 `author_id` 关联到 `users(id)`，使用 `ON DELETE RESTRICT`。
- 索引 `idx_messages_author_created(author_id, created_at DESC, id DESC)` 支持按作者倒序查阅记录。

## 迁移与兼容性

`<迁移目录和当前版本>`。说明已有数据如何回填、旧程序能否继续运行以及回退是否有损。业务约束见[留言示例规格](../openspec/specs/messages/spec.md)。
