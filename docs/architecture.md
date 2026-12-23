# 系统架构

以下以留言服务为例。接入时替换系统参与者、关键请求和设计取舍。

## 请求边界

```mermaid
flowchart LR
    B[浏览器] --> W[请求入口]
    W -->|页面和资源| A[静态站点]
    W -->|业务 API| G[应用服务]
    G --> P[(数据库)]
```

静态站点提供页面，应用服务处理身份验证和数据读写。入口转发请求时保留认证信息，个人记录不进入共享缓存。

## 后端边界

```mermaid
flowchart LR
    R[Router] --> A[鉴权中间件]
    A --> H[Handler]
    H --> S[Service]
    S --> D[Repository]
    D --> M[(数据库)]
```

路由负责装配依赖，业务服务校验留言内容，数据访问层负责写入与查询。

## 关键链路

```mermaid
sequenceDiagram
    participant B as 浏览器
    participant G as 应用服务
    participant M as 数据库
    B->>G: 提交留言
    G->>G: 确定登录身份并校验正文
    alt 正文为空
        G-->>B: 提示内容不能为空
    else 正文有效
        G->>M: 保存作者和正文
        M-->>G: 返回留言编号
        G-->>B: 返回新增留言
    end
```

## 数据设计取舍

作者由已验证的身份确定。列表按作者和创建时间查询，时间相同时按编号排序。查询时限制数据归属，避免其他用户的记录进入响应。

具体表关系见[数据字典](database-structure.md)，接口行为见[产品地图](product.md)。
