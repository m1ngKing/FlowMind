# 07　Java 工作流引擎

## 先跑一个不需要模型的流程

打开[工作台](http://127.0.0.1:5173/)，进入「模板中心」，创建「客服咨询分流」副本。进入「编辑工作流」查看五个节点。这里用两条消息比较分支。

| 输入 | 条件分支 | 结果汇合 |
| --- | --- | --- |
| 紧急，付款后出现故障 | 命中「紧急」或「故障」 | 咨询原文和优先处理建议 |
| 请问什么时候发货 | 未命中 | 咨询原文和常规处理建议 |

```mermaid
flowchart LR
  A[用户输入] --> B[1 条件分支]
  A --> C[2 整理咨询原文]
  B -->|命中| D[3 优先处理]
  B -->|未命中| E[4 常规处理]
  C --> F[5 结果汇合]
  D --> F
  E --> F
```

第一轮的两个节点共用用户输入。第二轮只执行选中的模板。第三轮按第 2、3、4 个节点的连线顺序合并，跳过的路径不会贡献空行。示例仅输出处理建议。

## 顺着代码看一次执行

1. [Editor.vue](../../web/src/Editor.vue) 保存每个节点的上游编号列表 `after`。接收条件输出的节点用 `branches` 记录上游编号与布尔值，true 表示命中。拖动和下拉菜单都能建立连接。要改变汇合顺序，可以取消勾选上游后依次重新勾选。
2. [Engine.order](../../server/src/main/java/dev/flowmind/Engine.java) 通过拓扑排序检测环，检查节点、配置和连线。条件节点按空格或逗号拆分关键词，只要包含其中一个即命中。两条路径都必须有去向，结果汇合至少要连接两个上游。
3. [Scheduler](../../server/src/main/java/dev/flowmind/Scheduler.java) 每轮找出所有上游都已有结果的节点。没有有效输入路径的下游会跳过。若还有其他有效上游，则用这些上游的输出继续执行。多条输入按连线顺序用换行符拼接。
4. 同轮只有一个任务时由请求线程执行。多个任务交给共享的 `ThreadPoolExecutor`，线程数为 4，队列容量为 48。`DelegatingSecurityContextCallable` 传递当前账号，`ExecutorCompletionService` 让协调线程按完成顺序收集结果和写入断点。某个任务失败后，同轮其他任务仍可完成并保存，下一轮等用户重试。并行调度不保证外部模型同时推理。
5. [RunsApi](../../server/src/main/java/dev/flowmind/RunsApi.java) 处理普通请求和 SSE。每次模型调用使用单独的 UUID，停止时按当前账号和运行编号找到 [WorkflowTask](../../server/src/main/java/dev/flowmind/WorkflowTask.java)，中断等待并通知 Python。只有唯一末端节点的模型输出才会逐段显示。

## 失败以后如何选择

| 场景 | 操作 | 结果 |
| --- | --- | --- |
| 输入有误或流程需要修改 | 修改后发送 | 用所选草稿或发布版完整重跑 |
| 模型或网络临时故障 | 服务恢复后点击「重试未完成节点」 | 保留原输入，跳过已完成的计算 |
| 主动停止或 Java 意外退出 | 重新打开会话，点击「从断点继续」 | 从最后保存的节点结果继续 |

[WorkflowLog](../../server/src/main/java/dev/flowmind/WorkflowLog.java) 在执行前保存节点配置、连线、版本、输入和最近的会话记录编号。每次运行从 RUNNING 进入 SUCCEEDED、FAILED 或 STOPPED。最终状态和运行记录在同一事务中提交。成功后清空断点数据，保留运行快照和执行结果。

恢复时，向 `POST /api/runs` 或 `POST /api/runs/stream` 传入 `resumeFrom`，值为原运行 UUID。Java 从登录账号所属企业和本人的记录读取快照。新运行获得独立编号，通过 `resumedFrom` 指向原记录。[V4 迁移](../../server/src/main/resources/db/migration/V4__workflow_attempts.sql)限制每次运行只能直接恢复一次。如果新运行也失败，可从新的失败记录继续。

复用节点的耗时记为 0，不重复统计 Token。未完成的模型节点从头发起调用，知识库与模型配置取执行时的值，外部接口可能再次计费。服务异常退出时，已完成但尚未写入断点的调用也可能重做。旧版运行没有断点。当前按单个 Java 实例设计，启动时会把数据库内遗留的 RUNNING 记录标记为 STOPPED，不会自动发起模型调用。

## 怎么验证

- [SchedulerTest](../../server/src/test/java/dev/flowmind/SchedulerTest.java) 用双线程屏障检验两个根节点同时执行，并检查工作线程身份和逆序连线的汇合结果。
- [WorkspaceTest](../../server/src/test/java/dev/flowmind/WorkspaceTest.java) 覆盖多级跳过、发布新版本后的失败重试、拒绝改写输入、启动恢复及 Token 统计。
- 本机联调在独立 PostgreSQL 测试库中执行，验证了中断 Java 进程后重启恢复、跨账号隔离和 8 个并发恢复请求去重。运行自动化测试的命令见 [README](../../README.md#验证)。
