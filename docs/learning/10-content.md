# 第 10 阶段 · AI 内容生成

运营人员录入一次商品资料，勾选小红书、朋友圈、商品详情页中的一个或多个渠道。每次生成得到一组个人草稿，可以逐篇修改，核对后复制到目标平台。

## 在本机体验

默认部署执行 `node scripts/compose.mjs up`。登录后进入[内容创作](http://127.0.0.1:15173/#content)，点击「填入示例」和「生成文案」。未配置模型时会显示「本地模板」，可完整体验编辑和保存。原有固定句式工作流仍可从页面底部打开。

### 让 Docker 接入本地千问

1. 先备份已有数据库。按[本地模型说明](03-streaming.md)准备 GGUF 权重。实测使用 Qwen2.5-1.5B-Instruct Q4_K_M。Docker 会运行 llama.cpp，无需再启动宿主机的模型服务。
2. 在仓库根目录运行以下 PowerShell 命令。把示例文件名替换为实际路径，后续命令在同一终端执行。

```powershell
$env:FLOWMIND_CONTENT_GGUF = (Resolve-Path 'D:\models\qwen2.5-1.5b-instruct-q4_k_m.gguf').Path
node scripts/compose.mjs check
node scripts/compose.mjs up
```

也可以把权重的绝对路径单独写在 `.flowmind/private/content-model.txt` 的第一行，不加引号。环境变量优先。路径文件和模型均不提交到 Git。启动脚本自动合并 [compose.content.yaml](../../compose.content.yaml)，以只读方式挂载权重。第七个服务 `copy-model` 仅在容器网络内提供接口，客服仍按原配置运行。首次拉取镜像需要联网，本地推理无需云端密钥。

已有镜像时用 `node scripts/compose.mjs start` 重启。切回模板模式前，先在模型配置仍生效时用 `node scripts/compose.mjs down` 停止服务，再清除环境变量和本地路径配置，重新启动。数据库卷保留。

直接在宿主机运行时，`ai/local.py` 可复用本地千问。若自行配置了外部兼容模型，需支持 JSON Schema，商品名、目标人群和部分商品资料会发送到该提供方，可能产生费用。仅用模拟资料测试。

## 一次生成如何完成

1. [Vue 3 创作页](../../web/src/ContentStudio.vue)通过 TypeScript 将商品名、卖点、目标人群、语气、渠道传给 Java。按钮在请求期间禁用。编辑区与资料分开，改动资料后需要生成新稿。
2. [Spring Boot 接口](../../server/src/main/java/dev/flowmind/ContentApi.java)校验字段、渠道和语气，用 RestClient 请求 FastAPI。模型调用发生在数据库事务外，避免等待模型时占用数据库事务。
3. [Python 生成逻辑](../../ai/content.py)把资料编码为 JSON，用 LangChain 的 `ChatPromptTemplate | model` 按渠道顺序调用模型。小红书强调选购场景，朋友圈引导提问，详情页说明用途。Pydantic 验证每份结果含非空标题、正文。
4. 程序把含阿拉伯数字的卖点片段从模型输入中剔除，将用户提供的规格原文放入各篇正文。例如「容量 350 毫升」不会交给模型换算。模型写出额外数字或命中部分夸张承诺、虚构体验用语时，该渠道回退到模板。过滤规则不能验证事实，发布前仍需人工校对。
5. 全部渠道通过校验后，Java 在同一事务中写入运行记录和 [个人草稿表](../../server/src/main/resources/db/migration/V7__content_drafts.sql)。两者共用编号。运行记录保存初稿、耗时和模型返回的 Token 用量，草稿保存最新编辑结果。重新生成会新增一份草稿。手动修改只保留最新版本。

## 接口与权限

所有接口沿用登录会话，写操作需要 CSRF 令牌。企业和账号取自服务端身份。成员可以管理自己的文案，管理员也无法打开其他成员的个人草稿。

| 请求 | 作用 |
| --- | --- |
| `GET /api/content/mode` | 返回配置模式 `model` 或 `local`，实际生成结果另有来源标记 |
| `POST /api/content` | 生成新稿，返回商品资料、各渠道文案、来源、编号和初始版本 1 |
| `GET /api/content?offset=0` | 按最近修改时间倒序返回个人草稿摘要，每页最多 20 份 |
| `GET /api/content/{id}` | 打开草稿，无访问权限或不存在时返回 404 |
| `PUT /api/content/{id}` | 提交 `revision` 与完整的 `items`，渠道及顺序须与生成时一致 |

生成请求示例

```json
{
  "product": "山岚随行杯",
  "facts": "容量 350 毫升，杯身为不锈钢，配可拆卸提带。",
  "audience": "通勤上班族",
  "tone": "自然亲切",
  "channels": ["小红书", "朋友圈", "商品详情页"]
}
```

模型全部通过时为 `model`。部分渠道回退为 `mixed`，全部回退为 `filtered`，未启用模型时为 `local`。请求超时、模型返回格式异常或渠道不匹配时，生成接口返回 502，不保存残缺的草稿。

编辑操作在 SQL 更新条件中同时匹配企业、账号、草稿编号和版本号。两个标签页都打开版本 1，第一个保存后版本变为 2，第二个用版本 1 保存会收到 409。此时先复制未保存的文字，再从草稿箱打开最新版本进行合并。

## 验收

- 运行[项目测试命令](../../README.md#验证)。Java 覆盖账号和企业隔离、并发版本检查、初稿保留及无效响应。Python 覆盖渠道顺序、规格保留、无模型模式、风险词和异常输出。
- 使用 `node scripts/compose.mjs test` 在本机运行[验收脚本](../../scripts/smoke.mjs)。每次都会新增模拟企业、账号、工单和草稿。脚本检查客服和通知流程，再验证生成、资料保留、草稿权限和过期写入拒绝。
- 浏览器实测包括键盘填入示例、模拟 502 后保留资料、复制全部渠道、编辑后刷新重开、第二次生成保留旧稿、从运行记录返回草稿，以及 375 和 320 像素宽度下的移动布局。

当前范围到个人草稿和手动复制为止。营销审核、触达与效果统计属于后续任务。
