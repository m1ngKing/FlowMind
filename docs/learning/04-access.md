# 04　账号、成员与企业隔离

## 先用两个浏览器窗口体验

1. 按 [README](../../README.md) 启动服务。若有旧数据，先用本机认领文件设置所有者账号。普通注册会创建新企业。
2. 在「成员管理」邀请一个未注册的邮箱，保留默认角色「使用者」。复制一次性链接，在同一台电脑的隐私窗口打开，输入指定邮箱注册。不会发送邮件。
3. 使用者在 AI 对话里提问、收藏应用。刷新所有者的页面，检查对话和收藏仍属于使用者。
4. 所有者刷新成员列表，将使用者改为编辑者。隐私窗口在下一次请求时需要重新登录，登录后可编辑知识条目和应用。发布入口仍由管理者控制。
5. 所有者停用该账号，检查旧登录失效且不能重新登录。重新启用后，成员可用原密码登录。
6. 用另一个未注册邮箱创建新企业。原企业新增的应用和资料应不可见。新企业有独立的示例模板与条目。

## 角色与数据范围

| 操作 | 所有者 | 管理员 | 编辑者 | 使用者 |
| --- | --- | --- | --- | --- |
| 查看企业知识库、运行和收藏应用 | 可以 | 可以 | 可以 | 可以 |
| 创建和编辑应用、维护知识条目 | 可以 | 可以 | 可以 | 无权限 |
| 发布应用版本 | 可以 | 可以 | 无权限 | 无权限 |
| 邀请、调级、启停编辑者和使用者 | 可以 | 可以 | 无权限 | 无权限 |
| 授予管理员、管理管理员 | 可以 | 无权限 | 无权限 | 无权限 |
| 查看其他成员的会话和运行记录 | 无权限 | 无权限 | 无权限 | 无权限 |

所有者固定，暂不支持转让。每个账号属于一家企业。当前企业成员能在工作台看到草稿并试运行，发布动作保存版本快照。邀请绑定指定邮箱，数据库只存邀请码摘要。链接由管理者自行交付，24 小时内只能使用一次。修改角色或启停成员会撤销此人发出的待接受邀请。

## 按一次请求阅读代码

1. [Gateway.vue](../../web/src/Gateway.vue) 首先调用 `GET /api/auth/session` 获取用户信息和 CSRF 令牌。[session.ts](../../web/src/session.ts) 在写请求中添加 `X-XSRF-TOKEN`，HTTP 401 会清空当前用户。多个同源标签页通过 BroadcastChannel 同步登录变化。
2. [AuthApi.java](../../server/src/main/java/dev/flowmind/AuthApi.java) 提供注册、登录、登出、修改密码和团队接口。[Accounts.java](../../server/src/main/java/dev/flowmind/Accounts.java) 用 BCrypt 校验密码，注册或接受邀请时在事务内写入成员关系。邀请通过行锁防止并发重复使用。
3. [SecurityConfig.java](../../server/src/main/java/dev/flowmind/SecurityConfig.java) 签发 8 小时有效的 JWT，以 HttpOnly Cookie 传递。每次请求检查签名、有效期、Redis 会话、账号启用状态和版本号。退出会移除当前会话，修改密码或角色会递增版本号，让该账号此前的登录在后续请求中失效。[Sessions.java](../../server/src/main/java/dev/flowmind/Sessions.java) 对同一邮箱的登录和改密尝试共用 10 分钟计数，成功清零，超过 8 次返回 429。
4. Spring Security 校验接口所需角色，业务代码进一步检查操作对象。[Workspace.java](../../server/src/main/java/dev/flowmind/Workspace.java) 从已验证身份获取企业和账号。查询应用与资料时限定企业，读取对话记忆和运行历史时再限定用户。查看 [Flyway 首版表结构](../../server/src/main/resources/db/migration/V1__workspace.sql) 中的复合主键和外键。
5. [PermissionsTest.java](../../server/src/test/java/dev/flowmind/PermissionsTest.java) 使用 MockMvc、内存 H2 和模拟会话服务测试越权访问。单元测试不依赖本机 Redis。部署时另用真实 PostgreSQL 和 Redis 验证退出、改密、邀请、停用、限流与跨企业访问。

## 数据库与会话配置

- Windows 本机开发使用 [local-services.ps1](../../scripts/local-services.ps1)。脚本需要 PostgreSQL 的 initdb、pg_ctl、psql 和可运行的 Redis 服务端。首次执行会创建独立数据目录和随机密码。请保留 `.flowmind/private/`，其中包含数据库、私有配置和认领入口。Redis 仅保留内存数据，重启后需要重新登录。
- 使用自备数据库时，先创建空 PostgreSQL 库，授权项目用户建表。配置 `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`、`SPRING_DATA_REDIS_HOST`、`SPRING_DATA_REDIS_PORT`、`SPRING_DATA_REDIS_PASSWORD` 和 `FLOWMIND_JWT_KEY`。签名密钥使用至少 32 字节随机数据的十六进制文本。不要将这些值写进仓库。
- [LegacyImport.java](../../server/src/main/java/dev/flowmind/LegacyImport.java) 在给出迁移参数时以只读模式打开旧 H2。运行前先准备仅当前用户可访问的私有目录，备份原文件，停止旧服务。完成后旧空间处于待认领状态，认领文件中的链接仅用一次。重复启动会跳过已导入的空间。
- 本机版使用回环地址和 HTTP。当前邀请、认领和登录都在本机演示。对外部署前还需配置 HTTPS、Secure Cookie、邮箱验证、密码找回和服务访问边界。[工单中心](08-service-desk.md)将个人查询和企业处理权限分开，只有确认转交的工单才进入企业队列。
