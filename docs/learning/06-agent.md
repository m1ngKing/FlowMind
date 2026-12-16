# 06　客服 Agent 怎样选工具

打开[智能客服助手](http://127.0.0.1:5173/#support)，使用内置的单个客服节点。其他工作流的节点仍按已有流程执行。更新依赖和启动顺序见 [README](../../README.md)。MCP 服务由 Python 按需启动，无需额外开端口。

## 先走一遍

1. 用所有者、管理员或编辑者账号新建会话，发送“查物流”。没有订单号时，助手会先追问。
2. 打开「示例订单」并生成两笔本人的模拟订单。选择「填入订单号」，检查输入框后发送。展开执行步骤，查看工具名称、结果和耗时。
3. 发送“我要申请售后”。核对商品和订单号，写明问题，再点「确认创建工单」。刷新后仍能看到相同的工单编号。
4. 选择另一笔订单申请售后，在确认前发送“先不办了”。会话继续后旧草稿失效。已经创建的工单不会被这句话撤销。
5. 另开会话，分别测试“申请售后需要哪些材料？”和“收到商品后多久可以退货？”。前者调用 MCP，后者走原有的知识检索。材料清单是演示说明，退货资格仍需人工核实。

## 从输入追到数据库

| 环节 | 代码入口 | 要观察的行为 |
| --- | --- | --- |
| 发送 | [Studio.vue](../../web/src/Studio.vue) | 「示例订单」只填入文字，用户决定何时发送。 |
| 分派 | [Engine.java](../../server/src/main/java/dev/flowmind/Engine.java) | 内置智能客服调用 Python 的 `POST /agent/plan`。政策问答继续用知识库。 |
| 选工具 | [agent.py](../../ai/agent.py) | LangGraph 先判断候选工具，LangChain 用 `bind_tools` 把候选描述传给本机模型。若结果超出允许范围、与明确意图冲突或模型不可用，采用本地规则。 |
| 执行 | [ServiceAgent.java](../../server/src/main/java/dev/flowmind/ServiceAgent.java) | 订单号取自用户原文或本人同会话的上一轮有效操作。即使模型返回其他订单号，Java 也不会采用。 |
| 人工确认 | [TicketCard.vue](../../web/src/TicketCard.vue) 和 [TicketsApi.java](../../server/src/main/java/dev/flowmind/TicketsApi.java) | 用户核对后，前端提交运行编号、确认标志和申请说明。后端从已保存的结果获取订单号并校验。 |

## 工具都能做什么

- `get_order` 和 `track_shipment` 调用 Java 的 [Orders](../../server/src/main/java/dev/flowmind/Orders.java)，与订单和物流查询接口共用服务。每次按企业、账号和订单号查询。问到别人或不存在的订单会得到同一种提示。
- `prepare_ticket` 只产生申请草稿。使用者可查询，但无权确认工单。模型没有创建工单的工具。
- `service_guide` 通过 MCP 客户端的标准输入输出通道调用 [service_mcp.py](../../ai/service_mcp.py)。工具只返回固定的材料清单。调用失败时记录失败，提示稍后再试。
- `knowledge` 使用现有的[知识库问答](05-rag.md)。外部模型配置不会用于工具选择，知识库生成仍遵循原有模型配置。

## 为什么多次确认只创建一张

`POST /api/tickets/{runId}/confirm` 先检查登录角色、申请说明、运行归属和草稿类型。事务内锁住本人订单行。如果这笔订单已有工单，则直接返回原记录。否则确认草稿仍是该会话最新的运行，再插入工单。[V3 迁移](../../server/src/main/resources/db/migration/V3__service_orders.sql)还为企业、账号和订单号建立联合主键。这个演示版本每笔订单只能建一张工单。

## 复测重点

- [Python 测试](../../ai/test_agent.py)覆盖补充订单号、间接提问、取消、模型异常、MCP 子进程调用和工具不可用。
- Java 的 [PermissionsTest](../../server/src/test/java/dev/flowmind/PermissionsTest.java) 和 [WorkspaceTest](../../server/src/test/java/dev/flowmind/WorkspaceTest.java) 覆盖角色、数据隔离和工单确认。构建与测试命令见 [README](../../README.md#验证)。
- 在独立 PostgreSQL 测试库联调时，对同一草稿同时确认 8 次，检查返回的工单编号相同，且 `GET /api/tickets` 只新增一条。再用另一账号访问该订单和草稿，确认没有返回商品或工单详情。

当前未连接商城、物流公司和真人客服。示例订单由用户手动生成。工单仅记录在本机，无法实际办理退货或退款。
