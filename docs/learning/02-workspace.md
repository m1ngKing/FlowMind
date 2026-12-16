# 从一条退货问题跟到执行记录

## 调用顺序

1. [Studio.vue](../../web/src/Studio.vue) 生成请求编号、会话编号，提交给 POST /api/runs。应用、会话和单次请求各自使用独立编号。
2. [RunsApi](../../server/src/main/java/dev/flowmind/RunsApi.java) 校验输入和重复请求。[Engine](../../server/src/main/java/dev/flowmind/Engine.java) 对节点排序，将问答节点交给 Python 的 POST /support。
3. [main.py](../../ai/main.py) 中的 LangGraph 查询当前条目。命中时直接引用，或在显式启用模型时通过 LangChain 生成回复。未命中时进入人工核实提示分支。
4. [Workspace](../../server/src/main/java/dev/flowmind/Workspace.java) 使用 Spring JDBC 写入 H2。查询上轮时同时限定应用和会话编号，排除失败记录。每次保存后工作台刷新列表和统计。

## 复现首次联调

按 [README](../../README.md) 启动本地服务，使用初始条款和本地模式。用 PowerShell 发送以下请求。

```powershell
$url = 'http://127.0.0.1:18180/api/runs'
$body = @{message='收到耳机后多久可以退货？'} | ConvertTo-Json
$r = Invoke-RestMethod -Uri $url -Method Post -ContentType 'application/json; charset=utf-8' -Body $body
$r.id
$r.answer
```

| 操作 | 实际观察 |
| --- | --- |
| 输入退货问题 | 200，返回 UUID、签收后 7 天、退货政策 §1、执行步骤和耗时 |
| 改问优惠券 | 200，无引用，建议人工核实 |
| message 只有空格 | 400，Java 拒绝请求 |
| 仅启动 Java 时提交退货问题 | 502，返回 AI 服务不可用及失败节点 |
| 同一 threadId 追问“那需要什么条件？” | 结合前一轮命中退货条款，新会话不继承 |
| 测试库修改退货期限 | 同一会话追问返回修改后的 30 天，随后恢复样例 |
| 重启 Java | 独立文件库中的 7 条记录仍在，最新编号一致，可以继续追问 |

自动化测试用内存 H2 和本地 HTTP 替身隔离外部服务。另用实际 Java 与 Python 服务进行上述联调，未调用付费模型。

## 下一步学习

可从调整关键词、给追问规则补测试开始。当前检索只匹配明确关键词，适合验证调用路径。向量召回、完整多轮上下文、权限和工具执行需要独立设计和验收。
