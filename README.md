# FlowMind

FlowMind 是一个支持企业成员协作的本地 AI 工作流工作台。首个业务场景是电商售后。可以编辑知识条目、提问、核对答复依据、保存会话，也可以连接节点并试运行自己的工作流。

[项目进度](PROGRESS.md) · [需求初稿](docs/requirements/overview.md) · [前端规范](design-system/flowmind/MASTER.md) · [账号与权限](docs/learning/04-access.md) · [开发任务](https://github.com/m1ngKing/FlowMind/issues)

## 本地启动

使用 JDK 21、Maven、Python 3.12 和 Node.js 24。下面的 PowerShell 命令从仓库根目录执行。首次安装或依赖变化时运行以下命令。

```powershell
python -m venv .venv
& .\.venv\Scripts\python.exe -m pip install -r ai/requirements.txt
npm.cmd --prefix web ci
```

先准备 PostgreSQL 17、pgvector 和 Redis。按 [RAG 环境配置](docs/learning/05-rag.md) 安装扩展文件、准备本地向量模型。本机 Windows 开发环境执行 `& .\scripts\local-services.ps1`，在 `127.0.0.1` 启动独立 PostgreSQL（15432）和 Redis（16379）。安装位置不同可传 `-PgBin` 和 `-RedisBin` 指向各自的可执行文件目录。首次运行生成私有配置，重启电脑后可重复执行。其他环境见[数据库与会话配置](docs/learning/04-access.md)。

本机启用 RabbitMQ 时，在启动 Java 前执行 `& .\scripts\local-rabbit.ps1`。首次使用需准备 Erlang 和 RabbitMQ。未配置消息队列时，Java 定时读取数据库并投递通知。已启用队列时，断连期间的通知会等待恢复后补发。[工程化与部署](docs/learning/09-operations.md)介绍依赖位置、监控和故障验证。

分别在三个终端启动服务，保持窗口运行。Python 的两种启动方式只选一种。修改 Java 后重新打包并启动。按 Ctrl+C 停止相应服务。

| 服务 | 启动命令 | 本机端口 |
| --- | --- | --- |
| Python + 本机千问 | `& .\.venv\Scripts\python.exe ai/local.py` | 18181、18182 |
| Python 规则模式 | `& .\.venv\Scripts\python.exe -m uvicorn main:app --app-dir ai --host 127.0.0.1 --port 18181` | 18181 |
| Java | `mvn -f server/pom.xml clean package` 成功后运行 `java -jar server/target/flowmind-0.1.0.jar` | 18180 |
| Vue | `npm.cmd --prefix web run dev -- --strictPort` | 5173 |

本机千问需要准备 llama.cpp 的 llama-server 和 GGUF 权重。[本地模型与流式对话](docs/learning/03-streaming.md) 介绍了文件位置、替代路径、运行方式和验收步骤。仓库不含模型文件。规则模式无需下载权重。

打开[工作台](http://127.0.0.1:5173/)。Vite 将 /api 请求转发给 Spring Boot。[健康接口](http://127.0.0.1:18180/api/health) 只检查 Java 是否在线，详见[第一个接口](docs/learning/01-health.md)。

## Docker Compose 独立环境

安装 Node.js 24 和带 Compose 的 Docker，启动 Linux 引擎。从仓库根目录运行 `node scripts/compose.mjs up`，首次构建需要联网。六个服务启动后会创建测试企业并执行客服验收。打开 [15173 工作台](http://127.0.0.1:15173/) 创建自己的企业空间。容器默认使用规则模式，账号和数据独立于 5173 开发环境。

已有镜像时，运行 `node scripts/compose.mjs start` 可直接启动，不拉取镜像或写入测试数据。代码变化后请重新运行 `up`。使用 `node scripts/compose.mjs test` 重跑验收，使用 `node scripts/compose.mjs down` 停止并保留数据。详见[部署与验收记录](docs/learning/09-operations.md)。

## 第一次登录

- **升级旧工作台**　先停止旧 Java 服务并备份 `.flowmind/workspace.mv.db`。首次启动新版 Java 时在上述命令末尾加 `--flowmind.legacy=.flowmind/workspace`，完成后在本机打开 `.flowmind/private/claim.html`，点击「设置邮箱和密码」。用未注册过的邮箱认领原空间。不要分享文件或链接。后续启动无需迁移参数。
- **创建新企业**　在登录页点击「没有账号？创建企业空间」。注册者成为新空间的所有者。此操作不会导入旧数据。
- **加入现有企业**　由所有者或管理员在「成员管理」选择角色并生成邀请链接。受邀人在本机用指定邮箱注册，链接一次有效，24 小时后过期。可用浏览器隐私窗口模拟另一位成员。当前没有邮件发送和邮箱所有权验证。
- **个人设置**　在「空间设置」修改显示名称、修改密码或退出。密码至少 10 个字符，最多 72 个 UTF-8 字节。每个邮箱只能加入一家企业。

## 试用路径

登录页右上角或工作台顶栏可以切换「晴日海岸」和「星夜灯塔」、暂停或恢复背景动画。手机登录后在导航菜单内设置。偏好保存在当前浏览器，系统开启减少动态效果时自动使用静态背景。

使用所有者账号登录，在[AI 对话](http://127.0.0.1:5173/#chat)里输入“用一个例子解释工作流”，观察文字分段出现。可以点击「停止生成」或新建会话。

1. 打开「智能客服助手」，发送“退货期限是多久？”，展开执行步骤。追问“那需要什么条件？”可沿用上一轮的主题。切换到新会话后再问，观察人工核实提示。
2. 在「知识库」点击「上传文档」，选择[会员积分示例](docs/examples/membership.md)，检索“会员的积分什么时候过期？”。打开智能客服助手发送同一问题，展开「核对原文」查看引用片段。也可以使用「添加条目」维护关键词政策。规则模式直接展示原文，模型模式根据检索内容生成回答。示例仅用于学习。
3. 从「模板中心」复制销售数据分析，输入 `120, 350, 80`。编辑工作流，添加文本模板节点，填入 `本日汇总：{{input}}`，保存并发布。切换到发布版试运行。
4. 输入非数字，进入「运行记录」筛选失败项。详情可查看失败步骤并带入原输入，修改后点击发送会完整重跑。
   如果原输入正确，临时故障已排除，可以在会话中选择「重试未完成节点」。主动停止或 Java 意外退出后，重新打开会话可选「从断点继续」。
5. Ctrl / Command + K 搜索应用。可在更多操作收藏、复制应用，在空间设置修改名称。旧原型的同源浏览器草稿可从「我的应用」按名称导入，节点使用新应用的默认配置。
6. 在[智能客服助手](http://127.0.0.1:5173/#support)发送“查物流”。点击「示例订单」→「生成示例订单」，选择「填入订单号」并发送。再说“我要申请售后”，核对申请说明后点击「确认提交工单」。另开会话询问“申请售后需要哪些材料？”，展开步骤查看 MCP 返回的清单。[Agent 实现与验收](docs/learning/06-agent.md)介绍工具选择、权限与重试。
7. 从「模板中心」复制「客服咨询分流」。分别发送“紧急，付款后出现故障”和“请问什么时候发货”，展开执行步骤比较分支和汇合结果。示例只生成建议，不会通知客服。详见 [Java 工作流引擎](docs/learning/07-workflow.md)。
8. 遇到知识库未收录的问题，或主动发送“转人工”，核对说明和共享范围后提交。所有者或管理员在「工单中心 → 企业队列」接单，填写回复并办结。提交人可以在原会话刷新处理进度，也可在「工单中心」查看回复。[人工转接与工单处理](docs/learning/08-service-desk.md)包含完整演示步骤。

9. 办结后，提交人点击顶栏铃铛里的工单通知，进入「工单中心」查看对应回复。Flyway V6 仅为升级后办结的工单生成通知。

## 数据和运行边界

- 应用、知识库和发布版本按企业共享，会话、运行、通知和收藏按账号隔离。[角色表和测试步骤](docs/learning/04-access.md)说明各角色可用的功能。PostgreSQL 保存业务数据，Redis 保存会话和登录限流计数。本机开发模式仅供学习，勿开放到公网。不要提交 `.flowmind/` 或放入真实客户资料。
- 企业文档采用本地向量检索，手工条目采用关键词匹配。上传内容供同一企业的成员查看。删除文档会删除分块和向量，历史回答仍保留当时引用的片段。
- 内置智能客服的单个客服节点支持 Agent。订单与物流使用本人生成的示例数据。所有者、管理员和编辑者确认后可提交工单，每笔订单限一张，无订单的一般咨询每个会话限一张。企业客服异步处理，不会自动退款或通知外部商家。升级前请备份 PostgreSQL，更新 Python、Java 和前端。Flyway V5 迁移的旧工单保留为仅本人可见，需本人明确转交才进入企业队列。
- 使用 ai/local.py 时由本机执行推理，无需云端密钥。若改用外部兼容 API，使用上表中的 uvicorn 命令，在启动前仅为 Python 进程设置 `FLOWMIND_MODE=model`、`FLOWMIND_URL`、`FLOWMIND_MODEL` 和 `FLOWMIND_KEY`，再重启该服务。使用外部接口时会将输入、对话上下文或命中条款发送至配置的模型提供方，可能产生费用。不要将密钥放进前端或提交仓库。未返回 Token 用量时显示未知。
- 工作流支持 1 至 12 个节点。草稿允许暂存未完成配置，运行和发布时校验。条件按任一关键词命中，同轮就绪的节点可并行执行。多个上游按连线顺序合并，忽略跳过的路径。
- 升级前备份 PostgreSQL。Flyway V4 新增运行快照和断点表。每个数据库只启动一个 Java 实例，启动时会将上次中断的运行标为已停止。旧记录没有断点，可完整重跑。
- 断点恢复沿用原流程、输入和历史消息，已完成的节点直接复用。未完成的节点重新执行，读取当前知识库和模型配置。停止会通知 Python 取消推理。外部服务是否立即停止及如何计费取决于提供方。

## 验证

```powershell
mvn -f server/pom.xml test
& .\.venv\Scripts\python.exe -m unittest discover -s ai -v
& .\.venv\Scripts\python.exe -X utf8 ai/evaluate_rag.py
npm.cmd --prefix web run build
```

[server](server/) 管理工作空间和执行图，[ai](ai/) 用 FastAPI、LangGraph 与 LangChain 处理问答，[web](web/) 提供 Vue 3、TypeScript 和 Vue Flow 操作界面。
