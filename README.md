# FlowMind 企业 AI 工作流、智能客服与内容创作

**把售后处理流程画出来，运行一次，再逐步核对结果。** 客服可以查订单、对照企业文档回答问题，遇到需要人工判断的申请，先让用户确认，再交给同事接单处理。

[界面预览](#界面预览)　[流程实测](#一次分流如何执行)　[知识引用](#回答依据在哪里)　[人工工单](#谁能提交工单)　[内容创作](#ai-内容生成)　[源码导览](#源码导览)　[系统架构](#系统架构)　[测试结果](#测试结果)　[快速启动](#快速启动)

## 界面预览

![FlowMind 工作台，显示应用入口、当天运行统计和最近运行记录](docs/media/workspace.png)

在侧栏搜索应用、收藏常用工作流，或展开「AI 自动化」进入内容创作、营销活动、数据分析、自动化办公和多智能体协作。工作台汇总近期运行与用量。

| 晴日海岸 · AI 对话 | 星夜灯塔 · AI 对话 |
| :---: | :---: |
| [![晴日主题的快捷提问和输入框](docs/media/chat-day.png)](docs/media/chat-day.png) | [![星夜主题的流动光球与波纹](docs/media/chat-night.png)](docs/media/chat-night.png) |

点击上图可放大查看。进入对话后，用户可以搜索历史会话、复制回答、编辑提问，或展开运行详情核对耗时和执行步骤。

## 一次分流如何执行

打开「客服咨询分流」，选择示例或输入客户原话，发送后查看处理建议和分支路径。

| 选择咨询示例 | 查看节点与连线 |
| :---: | :---: |
| [![客服咨询分流新会话](docs/media/triage.png)](docs/media/triage.png) | [![条件分支与结果汇合](docs/media/workflow.png)](docs/media/workflow.png) |

> 紧急，付款后出现故障，订单没有更新。

同一条咨询同时进入两个节点。节点 1 判断优先级，节点 2 整理咨询原文。由于命中“紧急”和“故障”，节点 3 生成优先处理建议，节点 4 被跳过。节点 5 按连线顺序合并原文与建议。

![三轮执行路径，优先处理已完成，常规处理已跳过，最终合并咨询与处理建议](docs/media/result.png)

**失败后如何继续？** Java 引擎先用拓扑排序检查环，再用有界线程池并行执行依赖已满足的节点。任务按完成顺序写入断点，汇合时按连线顺序拼接。重试沿用原运行快照，复用已完成的节点结果，避免重复调用模型。

## 回答依据在哪里

在「知识库 → 企业文档」点击「导入售后示例」，确认后检索“退货运费谁承担？”。打开智能客服助手，发送同一问题并核对第 3 个片段。[售后服务手册](web/src/售后服务手册（演示）.md)覆盖退换货、寄回运费、退款、破损漏发、保修、物流和工单。示例仅用于演示，导入后当前企业的客服会引用其中的条款，可在文档列表删除。需要编辑权限和本地 BGE 模型。

用户问“会员积分什么时候过期？”系统从《会员服务手册》定位到“自到账之日起有效期为十八个月”。展开引用即可核对原文、页码、片段位置和相似度。

![智能客服回答会员积分问题并展开第 1 页原文](docs/media/knowledge.png)

- **检索**　LangChain 按最多 360 个字符切分文档，重叠上限为 56 个字符。ONNX Runtime 运行 BGE 中文模型，生成 512 维向量。pgvector 在当前企业内按余弦相似度取前 3 条，过滤低于 0.60 的片段。
- **回答**　LangGraph 按检索结果分支。规则模式展示原文，本地千问模式结合证据生成回答。未命中时提示人工核实。历史回答保留当次引用快照。
- **记忆**　普通对话按账号、应用和会话读取最近 4 轮成功记录。知识问答只沿用上一轮问题和来源，追问时重新核对当前条款。

## 检索算法对比

导入售后示例后，在知识库输入“退货时赠品要一起退吗？”，点「算法对比」展开各路前三名。第 1 个片段的余弦相似度只有 0.547。启用补查后，原检索为空时才运行 BM25、RRF 和 BGE 交叉编码精排，客服可以引用这条退货政策。

在 8 个片段、28 道有依据的问题上，补查使 Recall@3 从 41.07% 升至 76.79%，两种策略对 8 道无依据题均返回空。移除 BM25 和 RRF 后补查指标相同。结果仅描述本次小样本检索实验。详见[算法、消融与模型配置](docs/learning/11-retrieval.md)和[逐题排名](docs/learning/11-results.json)。

<details>
<summary>查看知识库算法对比截图</summary>

![不同检索方法对赠品退回问题的排名和原文](docs/media/retrieval.png)

</details>

## Embedding 微调实验

用 [PyTorch 训练脚本](training/train.py)冻结文档向量，为每道训练题选取 3 个困难负样本，用 InfoNCE 微调 BGE 最后一层。8 轮后训练损失从 0.708 降至 0.428，但验证集 MRR@3 从 0.927 降至 0.917，客服继续使用原模型。

“售后申请需要哪些材料？”的正确片段始终排第一，微调后余弦却降至 0.59884，低于旧门槛 0.60。可查看[训练曲线、回归结果与复现步骤](docs/learning/12-embedding.md)，或用[单题对比脚本](training/compare.py)检查其他问题。训练在独立 Python 环境执行，无需改动线上知识库。

## 模型优化与跨文档评测

[五组训练实验](training/optimize.py)依次比较口语改写、每轮重选困难负样本、余弦退火与学习率调整。先用售后验证题选模型，再用办公制度校准门槛，最后在图书馆规则上检验。原模型的售后回归 Recall@3 从 42.86% 提至 62.50%，但图书馆 16 道无依据题中仍有 3 道返回片段。线上配置保持不变。

同机五组训练用时从 CPU 四线程的 34.49 秒缩短到 RTX 4050 的 5.70 秒，200 条预测排名和过滤结果一致。查看[消融实验、失败案例与复现步骤](docs/learning/13-generalization.md)和[逐题结果](docs/learning/13-results.json)。以上为离线向量检索数据，未使用混合检索补查。

## 客服大模型微调

“到期前三天可申请续借”能回答申请时间，无法推断能多借几天。[LoRA 与 QLoRA 训练实验](training/sft/finetune.py)让 Qwen2.5-0.5B-Instruct 在给定材料中引用一句原文，材料不足时拒答。两组各训练 540,672 个参数。

16 道模拟测试题中，BF16 基线和 LoRA 分别严格通过 6、12 道，NF4 基线和 QLoRA 分别通过 1、14 道。严格计分要求逐字匹配。忽略句末标点后，NF4 组在 8 道缺依据题上的正确拒答从 3 道增至 8 道。见[训练方法、逐题回答与显存对比](docs/learning/14-sft.md)。本实验独立运行，现有客服继续使用原模型。

## 从检索到微调模型回答

在知识库上传[安装服务说明](docs/examples/installation.txt)，输入“安装服务需提前几天预约？”，点击「模型对比」。BF16、LoRA、NF4、QLoRA 依次读取同一组检索结果。进入「智能客服助手」草稿后，可在「文档问答」切换适配器。默认客服仍使用原配置。

16 道模拟题中，QLoRA 路径精确回答了 5/8 道有依据题。无依据题中 4 道没有检索命中，另 4 道由模型拒答。查看[本机部署、权重合并与评测边界](docs/learning/15-deployment.md)或[逐题结果](docs/learning/15-results.json)。

<details>
<summary>查看四组模型回答与共享依据</summary>

![知识库模型对比](docs/media/models15.png)

</details>

## RAGAS 自动化评测与幻觉检测

在「知识库 → RAGAS 评测」切换四组模型，核对忠实度、回答相关性、上下文精确率和召回率。选择 LoRA，筛选「需核查」，可以看到一次原句匹配成功却答非所问的案例。用户问定金金额，模型引用了尾款支付时间。

[本机评测脚本](evaluation/run.py)用千问 1.5B 和 BGE 对公开模拟题评分。40 条模型原始输出中有 8 条需要复核，1 条通过了客服原句核对。看板展示离线报告，未接入企业实时聊天。详见[计分口径、裁判误判和复现方式](docs/learning/16-ragas.md)及[逐题结果](web/src/evaluation16.json)。

<details>
<summary>查看 RAGAS 评测看板</summary>

![模型切换、四项指标和原文复核](docs/media/evaluation16.png)

</details>

## 谁能提交工单

以耳机换货为例，Agent 能查订单和物流，也能准备申请草稿。**只有用户确认后，Java 服务才写入工单。** 客服接单并回复后，提交人从站内通知回到对应工单。

![已办结的换货工单，包含申请说明、关联订单、检索记录和客服回复](docs/media/ticket.png)

- LangChain `bind_tools` 将可选工具交给本地模型。LangGraph 根据意图缩小候选范围，模型不可用或选错工具时回退到规则。MCP 通过标准输入输出提供售后材料清单。
- Java 按企业、账号和订单号校验查询权限。工单办结与通知事件在同一数据库事务中提交。RabbitMQ 只传事件编号，消费者通过条件更新去重。
- 队列暂时离线时仍能保存回复。发送端退避重试，异常消息进入死信队列，重复投递不会把已读通知改回未读。

## AI 内容生成

一款随行杯要发小红书、朋友圈，还要写商品详情页。打开「内容创作」，点击「填入示例」和「生成文案」，就能在同一份商品资料旁逐篇校对、修改和复制。

![本地千问生成三份渠道文案，左侧为随行杯商品资料，右侧为可编辑的小红书草稿](docs/media/content.png)

- **保留规格**　LangChain 按渠道生成标题和场景短句，程序将“容量 350 毫升”等资料原文放入正文。生成内容触发风险词过滤时，对应渠道改用模板，页面提示生成来源。
- **保留原稿**　生成成功后，Java 在同一事务中保存运行记录和个人草稿。编辑只更新草稿，旧版本提交会收到冲突提示。文案由本人核对后手动复制，系统不会自动发布。
- **本机复现**　默认 Docker 环境可用模板体验完整流程。要运行截图中的本地千问，请按[内容模型配置](docs/learning/10-content.md)指定 GGUF 文件。

## 营销自动化

从个人草稿中选一篇文案，筛选模拟客户并设置执行时间。提交后，团队可以核对这份文案。管理员或所有者通过审核后，Spring 定时调度任务，通过 RabbitMQ 异步模拟触达。页面显示触达人数、点击人数和点击率，整个过程不会对外发送消息。

![营销活动的客户分群、计划时间与团队审核界面](docs/media/campaigns.png)

查看[营销活动代码](server/src/main/java/dev/flowmind/Campaigns.java)和[分群、审批与统计说明](docs/learning/10-campaigns.md)。

## AI 数据分析

所有者和管理员可在「数据分析」提问“各渠道点击率是多少？”。本地千问与 LangChain 识别报表，Java 从四种只读查询中选择对应语句，按当前企业和时间范围汇总。可以对照图表、数据表和 SQL 核对统计口径。未配置模型时支持规则识别。

![数据分析助手对比三个渠道的模拟点击率和汇总数据](docs/media/analytics.png)

详见[四种问法与验证步骤](docs/learning/10-analytics.md)、[问题分类](ai/analytics_plan.py)、[只读查询](server/src/main/java/dev/flowmind/AnalyticsApi.java)和[ECharts 图表](web/src/Analytics.vue)。

## 自动化办公

在「自动化办公」选择本周或上周，一键生成运营周报。Java 汇总团队工单与模拟营销数据，本地千问根据业务状态撰写摘要和建议。所有者或管理员可开启每周一上午 9 点（北京时间）自动归档，核对后下载 Word 或 Markdown。

![运营周报展示团队工单、模拟营销统计、下周建议和定时任务设置](docs/media/weekly.png)

查看[统计口径和验收方法](docs/learning/10-weekly.md)、[调度与归档](server/src/main/java/dev/flowmind/WeeklyReports.java)、[摘要生成](ai/weekly.py)和[预览与导出](web/src/Weekly.vue)。

## 多智能体协作

面对本周的客服工单和模拟营销记录，下周先处理什么？分析员选择优先事项，撰写员提出行动和验收方式，审核员检查目标是否一致。如果把跟进未结工单写成了复查已办结工单，规则会退回草稿。撰写员带着上一稿和修改意见重新起草，最多改写两次。

![多智能体协作页展示模拟营销的统计依据、行动计划和三个角色的输出](docs/media/collaboration.png)

三个角色共用本地千问。LangGraph 管理共享状态和条件分支，Java 校验流程并保存团队记录。未通过的末稿会标为需人工复核。详见[协作流程与验收](docs/learning/10-collaboration.md)、[角色实现](ai/collaboration.py)和[权限与记录](server/src/main/java/dev/flowmind/CollaborationApi.java)。

## 源码导览

从 [Vue 工作流编辑器](web/src/Editor.vue) 保存的节点和连线出发，沿着下表可以跟到一次运行的结果。Java 负责业务权限和流程执行，Python 负责检索处理、模型调用和工具规划。

| 想了解的问题 | 核心实现 | 设计与验证 |
| --- | --- | --- |
| 分支如何并行执行，失败后如何恢复？ | [拓扑校验](server/src/main/java/dev/flowmind/Engine.java)、[并行调度](server/src/main/java/dev/flowmind/Scheduler.java)、[快照与断点](server/src/main/java/dev/flowmind/WorkflowLog.java) | [工作流引擎](docs/learning/07-workflow.md) |
| 企业文档如何成为可追溯的回答依据？ | [文档分块与向量化](ai/knowledge.py)、[相似度检索](server/src/main/java/dev/flowmind/Knowledge.java)、[问答流程](ai/main.py) | [RAG 与检索测试](docs/learning/05-rag.md) |
| 模型能选择哪些工具？ | [工具规划](ai/agent.py)、[工具执行](server/src/main/java/dev/flowmind/ServiceAgent.java)、[MCP 服务](ai/service_mcp.py) | [Agent 与工具调用](docs/learning/06-agent.md) |
| 如何限制跨企业访问与重复提交？ | [登录与授权](server/src/main/java/dev/flowmind/SecurityConfig.java)、[确认工单](server/src/main/java/dev/flowmind/TicketsApi.java)、[工单中心](web/src/Desk.vue) | [权限设计](docs/learning/04-access.md)、[工单流程](docs/learning/08-service-desk.md) |
| 消息队列断开后如何补发？ | [事务发件箱](server/src/main/java/dev/flowmind/NotificationOutbox.java)、[RabbitMQ 消费者](server/src/main/java/dev/flowmind/RabbitNotifications.java) | [部署与异常验证](docs/learning/09-operations.md) |
| 如何生成多渠道文案并防止草稿被覆盖？ | [创作页](web/src/ContentStudio.vue)、[生成与过滤](ai/content.py)、[草稿事务与版本校验](server/src/main/java/dev/flowmind/ContentApi.java) | [AI 内容生成](docs/learning/10-content.md) |

## 系统架构

```mermaid
flowchart TD
    UI["Vue 3 · TypeScript · Vue Flow"] -->|HTTP / SSE| N[Nginx]
    N --> J["Java 21 · Spring Boot 3"]
    J -->|问答、工具规划、内容生成与多智能体协作| P["FastAPI · LangGraph · LangChain"]
    J --> DB[("PostgreSQL · pgvector")]
    J --> R[("Redis 会话与限流")]
    J -->|投递通知| Q["RabbitMQ"]
    Q -->|消费事件| J
    P --> B["BGE · ONNX Runtime"]
    P --> M["本地千问 · llama.cpp"]
    P --> T["MCP 售后指南"]
```

Spring Security、JWT 和 Redis 管理登录会话与角色权限。Flyway 维护数据库版本。Actuator 与 Micrometer 提供 Prometheus 格式的运行耗时、已知 Token 用量、失败状态及通知投递指标。

## 测试结果

| 验证场景 | 实测结果 |
| --- | --- |
| Java、Python 与检索回归 | 33 项 Java 测试、45 项 AI 服务测试、9 项微调与推理测试、6 个检索样例通过，另有 36 道检索评测题 |
| 多智能体协作 | 三个本地模型角色完成团队计划。固定响应测试覆盖改写、规则退回及三稿后停止 |
| 自动化办公 | 模拟周一调度边界和重复触发，核对周报统计及 Word、Markdown 五个章节 |
| AI 数据分析 | 四个示例问题经本地模型识别，报表数值与工单、活动记录一致，编辑者访问返回 403 |
| 营销活动 | 排除 6 位退订者，验证越权与重复审核被拒绝、到期执行和重复消费结果不变 |
| 内容创作 | 本地千问生成 3 个渠道的文案，浏览器验证复制、修改和重开。接口验证同企业其他账号不可访问，过期版本写入返回 409 |
| 同一申请并发确认 | 8 个并发请求仅创建 1 张工单 |
| 消息队列断连与重放 | 发送失败 2 次后恢复，第 3 次成功。重放 2 条消息未产生额外通知 |
| Docker Compose 部署 | 六个服务完成 3 轮客服验收，数据库中有 3 张已办结工单和 3 条已读通知 |
| 服务重启 | 核对账号、知识文档、分块、工单和已读记录数量，重启前后一致 |

截图和工单来自本地测试环境，使用模拟订单和示例商品。Docker 环境已验证 AI 对话、智能客服共用本地千问容器。表中数字来自功能测试，不代表生产流量或线上准确率。可查看 [Java 测试](server/src/test/java/dev/flowmind/)、[检索评测](ai/evaluate_rag.py)和[部署验收脚本](scripts/smoke.mjs)。

## 快速启动

准备 Node.js 24 和支持 Linux 容器的 Docker Compose。首次构建需要联网。以下命令默认启动六个服务，在独立数据卷中创建测试企业并执行客服和文案验收。

```bash
git clone https://github.com/m1ngKing/FlowMind.git
cd FlowMind
node scripts/compose.mjs up
```

打开 [本机工作台](http://127.0.0.1:15173/)，注册自己的企业空间。进入桌面侧栏「应用与工作流 → 模板中心」，复制「客服咨询分流」，发送“紧急，付款后出现故障，订单没有更新。”，展开执行步骤即可复现上图。使用本机千问或上传文档前，请先准备相应的[语言模型](docs/learning/03-streaming.md)或[向量模型](docs/learning/05-rag.md)。

[项目进度](PROGRESS.md)　[需求初稿](docs/requirements/overview.md)　[前端规范](design-system/flowmind/MASTER.md)　[开发任务](https://github.com/m1ngKing/FlowMind/issues)　[本地开发](#本地启动)　[测试命令](#验证)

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

从仓库根目录运行 `node scripts/compose.mjs up`，打开 [15173 工作台](http://127.0.0.1:15173/) 创建自己的企业空间。账号和数据独立于 5173 开发环境。指定[本地 GGUF 模型](docs/learning/10-content.md)后会启动第七个服务 `copy-model`，供 [AI 对话](http://127.0.0.1:15173/#chat)、[智能客服](http://127.0.0.1:15173/#support)、[内容创作](http://127.0.0.1:15173/#content)、[报表识别](http://127.0.0.1:15173/#analytics)、[周报摘要](http://127.0.0.1:15173/#weekly)和[多智能体协作](http://127.0.0.1:15173/#collaboration)共用。未指定权重时保留规则模式。

已有镜像时，运行 `node scripts/compose.mjs start` 可直接启动，不拉取镜像或写入测试数据。代码变化后请重新运行 `up`。使用 `node scripts/compose.mjs test` 重跑验收，使用 `node scripts/compose.mjs down` 停止并保留数据。详见[部署与验收记录](docs/learning/09-operations.md)。

## 第一次登录

在工作台点击左下角或右上角头像，进入「空间设置」上传、更换或移除头像。支持最大 5 MB 的 JPG、PNG 和 WebP，浏览器居中裁剪后只上传 192 × 192 缩略图。点击「保存修改」后随账号保存。

- **升级旧工作台**　先停止旧 Java 服务并备份 `.flowmind/workspace.mv.db`。首次启动新版 Java 时在上述命令末尾加 `--flowmind.legacy=.flowmind/workspace`，完成后在本机打开 `.flowmind/private/claim.html`，点击「设置邮箱和密码」。用未注册过的邮箱认领原空间。不要分享文件或链接。后续启动无需迁移参数。
- **创建新企业**　在登录页点击「没有账号？创建企业空间」。注册者成为新空间的所有者。此操作不会导入旧数据。
- **加入现有企业**　由所有者或管理员在桌面侧栏「空间管理 → 成员管理」选择角色并生成邀请链接。受邀人在本机用指定邮箱注册，链接一次有效，24 小时后过期。可用浏览器隐私窗口模拟另一位成员。当前没有邮件发送和邮箱所有权验证。
- **个人设置**　在「空间设置」修改显示名称、修改密码或退出。密码至少 10 个字符，最多 72 个 UTF-8 字节。每个邮箱只能加入一家企业。

## 试用路径

打开[客服咨询分流](http://127.0.0.1:15173/#triage)，新建会话后分别发送紧急故障和普通咨询示例。回答下方按轮次显示实际执行路径，点击「编辑工作流」可查看节点和条件。默认模板按关键词生成处理建议，不会自动派单。

打开[桌面 AI 对话](http://127.0.0.1:15173/#chat)，点击「新会话」查看示例提问。顶栏可切换晴日和星夜、暂停背景动画。在「历史会话」搜索提问或回答，展开「运行详情」查看步骤与耗时。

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
