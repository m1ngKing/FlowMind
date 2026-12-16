# 05　从一份文档到一条可核对的回答

## 在工作台试一次

在「知识库」上传 [membership.md](../examples/membership.md)，输入“会员的积分什么时候过期？”测试文档检索。点击「打开智能客服助手」，再次发送该问题。示例的答案是十八个月，展开「核对原文」可看到命中片段和位置。用“天气怎么样？”检查无关问题是否提示人工核实。普通 AI 对话使用独立提示词，企业检索由工作流中的「知识库问答」节点触发。

## 代码路径

1. [Library.vue](../../web/src/Library.vue) 将文件以 multipart 发送给 Java。所有成员可查看和测试检索，编辑者、管理员与所有者可以上传和删除。上传前请确认所有本企业成员都可阅读资料。
2. [Knowledge.java](../../server/src/main/java/dev/flowmind/Knowledge.java) 校验文件，并将正文交给 [knowledge.py](../../ai/knowledge.py)。文本使用 UTF-8，PDF 使用 pypdf 按页提取。每份最多 2 MB、6 万字符、60 页、240 个片段。加密 PDF 和纯扫描件无法使用。图文混排文件只读取可提取的文字。
3. LangChain 的 RecursiveCharacterTextSplitter 优先按段落、换行、中文标点切分。每片最多 360 字符，目标重叠 56 字符，不跨页。页内位置按规范化换行后的提取文本从 1 起算，包含首尾。TXT 与 Markdown 视为第 1 页。
4. ONNX Runtime 在 CPU 上运行 BGE，取首个 token 的向量并做 L2 归一化。[Flyway V2](../../server/src/main/resources/db/migration/V2__knowledge.sql) 创建文档和片段表。Java 通过事务一次性写入元数据、原文片段和向量，不保存原始文件。企业内同名或相同内容不能重复上传。
5. [Engine.java](../../server/src/main/java/dev/flowmind/Engine.java) 取得当前登录者的企业 ID，使用 pgvector 的余弦距离在企业范围内精确检索。当前最多取 3 个相似度达到 0.60 的片段。未建近似向量索引，适合本地小规模数据。
6. [LangGraph](../../ai/main.py) 结合文档片段和关键词条目生成回答。没有命中时返回人工核实提示。Java 保留返回给模型的片段快照，浏览器可展示页码、原文及余弦相似度。相似度只反映检索相关性，不能证明回答中的每个细节都有依据。删除文档会级联删除向量，已经保存的个人运行记录仍保留当时的引用。

## 新机器配置

- PostgreSQL 需要 [pgvector](https://github.com/pgvector/pgvector)。本机专用运行目录为 `E:\Projects\DevTools\FlowMindPg`，包含 PostgreSQL 17 的 bin、lib、share。使用 [Windows 社区构建](https://github.com/andreiramani/pgvector_pgsql_windows/releases/tag/0.8.7) 的 `vector.v0.8.7-pg17.zip`，归档 SHA-256 为 `acd9d678200e856623f0b7416f6f5d132ef8606a2273ff37f0fdf8a7f2c5d7d2`。把 vector.dll 放进 lib，vector.control 和 vector--0.8.7.sql 放进 share/extension。按 [README](../../README.md) 运行本机启动脚本。自备数据库需让数据库管理员先在目标库执行 `CREATE EXTENSION IF NOT EXISTS vector`，再启动 Java。
- 安装 [Python 依赖](../../ai/requirements.txt)。从 [Xenova/bge-small-zh-v1.5](https://huggingface.co/Xenova/bge-small-zh-v1.5/tree/75c43b069aac4d136ba6bc1122f995fedcfd2781) 取得下面两个文件，放在仓库同级的 `DevTools/FlowMindModels/bge-small-zh-v1.5/` 下，两个文件放在同一层。可通过 `FLOWMIND_EMBED_DIR` 指定位置。更换模型需要重新生成已有文档的向量。
- [tokenizer.json](https://huggingface.co/Xenova/bge-small-zh-v1.5/resolve/75c43b069aac4d136ba6bc1122f995fedcfd2781/tokenizer.json) 的 SHA-256 为 `48cea5d44424912a6fd1ea647bf4fe50b55ab8b1e5879c3275f80e339e8fae26`。
- [model_quantized.onnx](https://huggingface.co/Xenova/bge-small-zh-v1.5/resolve/75c43b069aac4d136ba6bc1122f995fedcfd2781/onnx/model_quantized.onnx) 的 SHA-256 为 `15b717c382bcb518ba457b93ea6850ede7f4f1cd8937454aa06972366cd19bcc`。

## 验收与局限

运行 `& .\.venv\Scripts\python.exe -X utf8 ai/evaluate_rag.py`。当前固定样例包括 3 道可回答问题、2 道无关问题和 1 道同主题但未提供相关信息的问题。6 道通过仅说明这组样本符合预期。实际语料需要另外评估召回率和误命中。长文档可能混合多个主题，建议按主题拆开。

真实 PostgreSQL 复测时可用两个测试企业各自上传资料，检查对方无法查看、检索或删除。再用同企业使用者检查只读权限。Java 单元测试使用 H2 和文本占位列，不包含 pgvector 的真实距离计算。上传和索引为同步操作，界面只在事务提交后标记就绪。当前仅供本机使用，上传前请确认文件来源可信。
