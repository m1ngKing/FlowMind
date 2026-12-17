# 09　工程化与部署

从一张办结工单观察系统。客服保存回复后，即便 RabbitMQ 临时离线，提交人也能在「我的工单」看到回复。队列恢复后，顶栏铃铛再出现一条提醒。

## 从事务到铃铛

1. [TicketsApi](../../server/src/main/java/dev/flowmind/TicketsApi.java) 在同一个 PostgreSQL 事务里保存办结结果和通知事件。Flyway V6 的 `ticket_notifications` 表兼作发件箱和站内收件箱。升级前先备份数据库，旧工单不会批量触发通知。
2. [NotificationOutbox](../../server/src/main/java/dev/flowmind/NotificationOutbox.java) 每轮最多处理 32 条，结束后等待 2 秒。发送前先在数据库预留 60 秒。Spring AMQP 等待 RabbitMQ 确认，发送失败按 2、4、8 秒递增等待，上限 60 秒。已确认但尚未送达的事件到期也会重发。
3. [RabbitNotifications](../../server/src/main/java/dev/flowmind/RabbitNotifications.java) 向持久化队列 `flowmind.ticket.resolved.v1` 发送事件 UUID。消费者只更新尚未送达的记录。重复消息无法把已读通知改回未读。单条消息消费最多尝试 3 次，仍然失败会进入同名加 `.dead` 的死信队列。数据库里未送达的事件仍会重发，持续失败时应排查消费者并检查死信积压。
4. Vue 请求 `GET /api/notifications/tickets`，由后端按当前企业和账号筛选。点击通知打开对应工单，调用 `PUT /api/notifications/tickets/{number}/read`。已读记录保留，当前没有定期清理任务。

## Windows 本机开发

在仓库根目录使用 PowerShell。按 [README](../../README.md) 准备 Java、Python 和前端依赖。将 Erlang/OTP 28.3 和 RabbitMQ 4.4.2 分别解压至工具目录下的 `otp` 和 `rabbitmq_server-4.4.2`。工具目录默认在 E 盘，可给第二条命令传 `-Tools` 指定其他路径。

```powershell
& .\scripts\local-services.ps1
& .\scripts\local-rabbit.ps1
```

然后启动 Python、Java 和前端。RabbitMQ 在本机 15672 端口提供 AMQP，未启用 Web 管理台。重启电脑后重新执行这两个脚本。凭据与本地数据放在 `.flowmind/private/`，不要上传或粘贴到日志中。未启用 `flowmind.rabbit.enabled` 时，同一个定时任务直接调用本地消费者，适合单机练习。

## 观察运行和异常

Spring Boot Actuator 与 Micrometer 提供 Prometheus 格式的采集端点。下面的命令适用于已执行本机 RabbitMQ 脚本的环境。先运行一次客服助手，再查看业务指标。

```powershell
$config = ConvertFrom-StringData (Get-Content -Raw .flowmind/private/rabbit.properties)
$headers = @{ 'X-FlowMind-Metrics' = $config['flowmind.metrics-key'] }
$response = Invoke-WebRequest -UseBasicParsing -Headers $headers -Uri http://127.0.0.1:18180/actuator/prometheus
$response.Content -split "`n" | Select-String '^flowmind_'
```

| 指标前缀 | 用途 |
| --- | --- |
| `flowmind_run`、`flowmind_node` | 按状态查看执行次数、累计时间和最大耗时 |
| `flowmind_tokens_reported`、`flowmind_tokens_unknown` | 分开记录已知 Token 总量和用量缺失的运行次数 |
| `flowmind_notifications_publish` | 区分发送成功和失败 |
| `flowmind_notifications_delivery` | 区分实际送达与忽略的消息 |

运行指标在事务提交后更新。未配置密钥或密钥长度不足 32 时禁止采集。监控密钥独立于用户登录，其他环境可设置 `FLOWMIND_METRICS_KEY`。指标随进程重启重置，保留历史趋势需另配 Prometheus 采集服务。

## Docker Compose 独立验收

准备 Node.js 24、Docker Linux 引擎和 Compose。Windows 使用 WSL 2 时先确认 `docker info` 能返回服务端信息。如果出现 `HCS_E_HYPERV_NOT_INSTALLED`，用 PowerShell 执行 `(Get-CimInstance Win32_ComputerSystem).HypervisorPresent` 检查虚拟机监控程序是否已加载。本机曾因启动项 `hypervisorlaunchtype` 被设为 `Off` 而无法创建虚拟机。按[微软 WSL 故障排查指南](https://learn.microsoft.com/zh-cn/windows/wsl/troubleshooting)恢复为 `Auto` 并重启 Windows 后，检查结果为 `True`，Docker Desktop 成功启动。

```powershell
node scripts/compose.mjs check
node scripts/compose.mjs up
```

- `check` 首次生成 `.flowmind/private/compose.env` 并校验配置。已有数据卷时请保留对应凭据。配置检查通过只说明 Compose 文件可解析。
- `up` 构建并等待服务就绪，再执行 [客服验收脚本](../../scripts/smoke.mjs)。Nginx 提供 Vue 静态文件并转发 API，关闭代理缓冲以支持流式响应。仅开放 [本机 15173](http://127.0.0.1:15173/)。Java、FastAPI、PostgreSQL 与 pgvector、Redis、RabbitMQ 均留在容器网络，监控端点也只在内部可用。
- FastAPI 默认使用规则模式。需要上传文档时，在首次启动前将 `FLOWMIND_EMBED_DIR` 指向包含 `tokenizer.json` 和 `model_quantized.onnx` 的 [BGE 模型目录](05-rag.md)。脚本复制缺少的文件并只读挂载。
- `node scripts/compose.mjs start` 使用已有镜像，等待服务就绪，跳过构建、拉取和客服测试。适用于平时启动或镜像仓库暂时不可达时恢复服务。必须保留原来的配置和镜像。此命令不会应用新的应用代码。
- `node scripts/compose.mjs test` 可再次验收。`up` 和 `test` 每次都会创建一个测试企业、两个账号及示例业务数据，保留以便排查。请只在专用测试环境执行。
- `node scripts/compose.mjs down` 停止并移除容器，保留数据库、Redis 和 RabbitMQ 的命名卷。

自动验收先核对六个服务和 Web 端口，再检查首页和健康接口返回 200、未登录访问通知返回 401、通过 Nginx 访问监控返回 404。随后覆盖知识问答、订单、MCP、转人工、并发确认、角色权限、接单、回复、通知去重和已读，并检查工单队列有活跃消费者。排查时可用 `docker compose --env-file .flowmind/private/compose.env ps` 查看服务状态。

## 本阶段实测范围

Windows 独立测试库在本机千问和规则模式下均跑通客服脚本。另行模拟队列断连，两次发送失败后第三次成功。重放两条重复消息没有新增通知，格式错误的消息进入死信队列。

Docker Desktop 的 Linux 引擎 29.10.2 与 Compose 5.8.1 完成以下验收。

- 全新构建中 Java 20 项测试通过，Python 依赖检查及前端构建通过。Flyway 在独立数据库完成 V1 至 V6 迁移。六个服务启动后，完整客服流程通过。
- 在 Edge 中通过 15173 上传[会员积分示例](../examples/membership.md)。BGE 和 pgvector 检索命中原文，回答包含“十八个月”和一条引用。规则模式通过 SSE 返回开始与结束事件，本次未验证容器内大模型逐字生成。
- 停止六个服务后，联网重建时曾遇到 Docker Hub 超时。用 `start` 从本地镜像恢复，核对账号、知识文档、分块、已办结工单和已读记录数量均未变化。再次执行 `test` 通过。
- 重试联网构建成功。首次部署、重启后复测和重新构建共完成三轮客服验收，数据库中有 3 张已办结工单和 3 条已读通知。容器内部使用独立密钥读取监控返回 200，Web 入口访问监控返回 404。
