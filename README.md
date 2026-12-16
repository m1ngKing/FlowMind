# FlowMind

FlowMind 是一个从智能客服场景起步的 AI 工作流项目。第一版希望让用户输入售后问题，查看答复、引用条款和执行步骤，资料不足时得到人工核实建议。

[项目进度](PROGRESS.md) · [需求初稿](docs/requirements/overview.md) · [界面设计规范](design-system/flowmind/MASTER.md) · [开发任务](https://github.com/m1ngKing/FlowMind/issues)

## 预览工作台

在项目根目录打开 PowerShell，首次运行时用 `npm.cmd ci` 安装锁定的依赖。

```powershell
Set-Location web
npm.cmd ci
npm.cmd run dev
```

打开终端显示的本地地址。点击「浏览模板」创建智能客服草稿，或点击横幅中的异常提示查看失败步骤。按 Ctrl + K 搜索应用。在 `web` 目录运行 `npm.cmd run build` 可以检查类型并构建前端。

[工作台原型](design-system/flowmind/pages/dashboard.md) 使用演示数据，可单独运行。草稿、收藏、显示名称和通知已读状态保存在当前浏览器，尚未连接 Java、Python 服务或真实模型。

## 检查 Java 服务

使用 JDK 21 和 Maven，在项目根目录运行以下命令。

```shell
mvn -f server/pom.xml spring-boot:run
```

看到 `Started FlowMind` 后，在浏览器打开 [GET /api/health](http://localhost:18180/api/health)。正常时会收到 HTTP 200 和 JSON 响应。

```json
{"service":"FlowMind","status":"UP"}
```

`UP` 仅表示 Java 服务可以响应 HTTP 请求。此接口不调用 Python、数据库或大模型。按 `Ctrl+C` 停止服务。

运行 `mvn -f server/pom.xml test` 可以自动验证状态码、响应类型和 JSON 字段。详见[第一个接口的学习笔记](docs/learning/01-health.md)。

## 客服示例

Python 服务通过 LangGraph 编排两条路径。默认演示模式使用本地示例条款，无需模型密钥。

| 输入示例 | 预期结果 |
| --- | --- |
| 收到商品后多久能退货？ | 返回示例退货条款、来源和执行步骤 |
| 有优惠券吗？ | 提示资料不足，建议联系人工客服 |
| 只有空格 | 拒绝无效输入 |

示例检索使用关键词匹配。向量检索、真实模型联调和网页问答仍在计划中。

## 代码结构

| 目录 | 技术 | 职责 |
| --- | --- | --- |
| [server](server/) | Java 21、Spring Boot | 接收问题，调用 Python 服务，返回运行编号和耗时 |
| [ai](ai/) | FastAPI、LangChain、LangGraph | 查询示例条款、选择回答路径、生成回复 |
| [web](web/) | Vue 3、TypeScript、Vite | 工作台原型，支持创建草稿、搜索应用和查看演示运行详情 |

## 在本地验证客服流程

在项目根目录使用 Python 3.12 创建虚拟环境。下面是 Windows PowerShell 命令，已有环境可直接运行最后一行。

```powershell
python -m venv .venv
& .\.venv\Scripts\python.exe -m pip install -r ai/requirements.txt
& .\.venv\Scripts\python.exe -m unittest discover -s ai -v
```

[测试用例](ai/test_main.py) 覆盖空输入、未命中、同时命中多条政策和模拟模型调用。测试范围限于 Python 服务。
