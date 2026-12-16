# FlowMind

FlowMind 是一个本地 AI 工作流工作台。首个业务场景是电商售后。可以编辑知识条目、提问、核对答复依据、保存会话，也可以连接节点并试运行自己的工作流。

[项目进度](PROGRESS.md) · [需求初稿](docs/requirements/overview.md) · [前端规范](design-system/flowmind/MASTER.md) · [联调记录](docs/learning/02-workspace.md) · [开发任务](https://github.com/m1ngKing/FlowMind/issues)

## 本地启动

使用 JDK 21、Maven、Python 3.12 和 Node.js 24。下面的 PowerShell 命令从仓库根目录执行。首次安装或依赖变化时运行以下命令。

```powershell
python -m venv .venv
& .\.venv\Scripts\python.exe -m pip install -r ai/requirements.txt
npm.cmd --prefix web ci
```

分别在三个终端启动服务，保持窗口运行。Python 的两种启动方式只选一种。修改 Java 后重新打包并启动。按 Ctrl+C 停止相应服务。

| 服务 | 启动命令 | 本机端口 |
| --- | --- | --- |
| Python + 本机千问 | `& .\.venv\Scripts\python.exe ai/local.py` | 18181、18182 |
| Python 规则模式 | `& .\.venv\Scripts\python.exe -m uvicorn main:app --app-dir ai --host 127.0.0.1 --port 18181` | 18181 |
| Java | `mvn -f server/pom.xml package` 成功后运行 `java -jar server/target/flowmind-0.1.0.jar` | 18180 |
| Vue | `npm.cmd --prefix web run dev -- --strictPort` | 5173 |

本机千问需要准备 llama.cpp 的 llama-server 和 GGUF 权重。[本地模型与流式对话](docs/learning/03-streaming.md) 介绍了文件位置、替代路径、运行方式和验收步骤。仓库不含模型文件。规则模式无需下载权重。

打开[工作台](http://127.0.0.1:5173/)。Vite 将 /api 请求转发给 Spring Boot。[健康接口](http://127.0.0.1:18180/api/health) 只检查 Java 是否在线，详见[第一个接口](docs/learning/01-health.md)。

## 试用路径

在[AI 对话](http://127.0.0.1:5173/#chat)里输入“用一个例子解释工作流”，观察文字分段出现。可以点击「停止生成」或新建会话。

1. 打开「智能客服助手」，发送“退货期限是多久？”，展开执行步骤。追问“那需要什么条件？”可沿用上一轮的主题。切换到新会话后再问，观察人工核实提示。
2. 在「知识库」添加资料或导入 UTF-8 TXT、Markdown，填写关键词并保存。关键词命中后显示引用标题。规则模式直接展示原文，模型模式根据条款生成回答。初始资料仅作学习示例。
3. 从「模板中心」复制销售数据分析，输入 `120, 350, 80`。编辑工作流，添加文本模板节点，填入 `本日汇总：{{input}}`，保存并发布。切换到发布版试运行。
4. 输入非数字，进入「运行记录」筛选失败项。详情可查看失败步骤并带入原输入，修改后点击发送会完整重跑。
5. Ctrl / Command + K 搜索应用。可在更多操作收藏、复制应用，在空间设置修改名称。旧原型的同源浏览器草稿可从「我的应用」按名称导入，节点使用新应用的默认配置。

## 数据和运行边界

- 当前为单人本地空间，无登录和租户隔离。用同一工作目录启动 Java，H2 数据保存在 `.flowmind/`，包含消息、条款、应用、运行结果和发布快照。不要提交数据库或放入真实客户资料。可用 `FLOWMIND_DB` 指定 H2 JDBC URL。
- 规则模式使用关键词检索、有限追问规则、文本模板、邮件关键词分类和数字计算。运行记录和统计来自实际调用。不会自动触达客户、提交工单或查询订单。
- 使用 ai/local.py 时由本机执行推理，无需云端密钥。若改用外部兼容 API，使用上表中的 uvicorn 命令，在启动前仅为 Python 进程设置 `FLOWMIND_MODE=model`、`FLOWMIND_URL`、`FLOWMIND_MODEL` 和 `FLOWMIND_KEY`，再重启该服务。使用外部接口时会将输入、对话上下文或命中条款发送至配置的模型提供方，可能产生费用。不要将密钥放进前端或提交仓库。未返回 Token 用量时显示未知。
- 工作流支持 1 至 12 个节点。独立分支按拓扑顺序逐个执行，多个上游按连线顺序合并。草稿允许暂存未完成配置，运行和发布时校验。发布保存节点快照，运行时仍读取当前知识库。界面可选择最新发布版。停止生成会中断 Java 等待，并通知 Python 取消推理。外部服务是否立即停止及如何计费取决于提供方。

## 验证

```powershell
mvn -f server/pom.xml test
& .\.venv\Scripts\python.exe -m unittest discover -s ai -v
npm.cmd --prefix web run build
```

[server](server/) 管理工作空间和执行图，[ai](ai/) 用 FastAPI、LangGraph 与 LangChain 处理问答，[web](web/) 提供 Vue 3、TypeScript 和 Vue Flow 操作界面。
