# 本机千问与流式对话

## 在开发机运行

已验证的配置为 llama.cpp b13368 的 Windows x64 CPU 版与 Qwen2.5-1.5B-Instruct Q4_K_M。下载[推理服务](https://github.com/ggml-org/llama.cpp/releases/tag/b13368)和[千问 GGUF 模型](https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF)，在仓库同级的 DevTools 目录准备以下文件。

- `DevTools/llama-b13368/llama-server.exe` 与压缩包内配套的动态库
- `DevTools/FlowMindModels/qwen2.5-1.5b-instruct-q4_k_m.gguf`

在仓库根目录运行 `& .\.venv\Scripts\python.exe ai/local.py`。如果文件在其他位置，可用 `--server` 和 `--model` 指定路径。按 [README](../../README.md) 运行 Java 和 Vue。不要同时启动规则模式占用 18181 端口。

[local.py](../../ai/local.py) 启动只监听回环地址的模型进程，每次生成临时访问令牌。等待模型就绪后启动 FastAPI。本机模型不需要云端 API 密钥，Token 是用量单位。GET /api/runs/model 返回接口位置和模型名称，不返回密钥或 URL。

## 一条消息如何显示到页面

1. [Studio.vue](../../web/src/Studio.vue) 生成运行编号，使用 [stream.ts](../../web/src/stream.ts) 发起 POST /api/runs/stream。原生 EventSource 无法携带这里的 POST 请求体，因此使用 fetch 和 TextDecoderStream 逐段读取 SSE，保留未接收完整的事件。
2. [RunsApi](../../server/src/main/java/dev/flowmind/RunsApi.java) 发送 start，再执行工作流。只有单一最终输出节点的生成片段会直接投递到对话区。中间节点内容留在执行详情。
3. [main.py](../../ai/main.py) 通过 LangGraph 路由。知识库没有匹配时只给出人工核实提示。生成节点使用 LangChain 的 astream，逐段输出 JSON 行。[ModelStream](../../server/src/main/java/dev/flowmind/ModelStream.java) 转换为 SSE 的 delta，检查最终回答与已收到的文字是否一致。
4. Java 将最终运行结果写入 H2 后发送 done。成功、失败和已停止以运行记录为准。工作流校验等未进入执行的错误使用 failed 事件。旧的 POST /api/runs 仍可返回单次 JSON。
5. 用户停止时，DELETE /api/runs/{id} 中断 Java 等待并通知 Python 取消对应任务，释放本机模型连接。已停止的运行保留问题，不将未完成的回复当作后续上下文。

## 边界与验证

- 普通模型对话使用相同应用、相同会话最近 4 轮成功记录，每轮回答最多取 1000 个 Unicode 码点。知识库检索仅保留上一轮问题和来源，以当前条款为准。
- 模型最长生成 768 个 Token。单次模型任务有 100 秒总超时。本地 1.5B 模型在长文测试中偶尔只给出简短回应，也可能遗漏格式要求。重要答复应核对条款原文。
- 在独立 H2 库验证中文分段显示、连续追问、取消后立即再次提问、客服条款引用、资料缺失和刷新恢复。模型日志确认释放被停止的任务。
- Java 测试覆盖缺少结束事件、Unicode 与换行、会话和失败状态。Python 测试覆盖模拟流、超时、规则模式和模型信息。测试使用本机 HTTP 替身和模拟模型，真实推理通过浏览器另行联调。
