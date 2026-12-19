# Gmail 邮件分类助手

在本机登录 FlowMind，打开「应用与工作流 → 智能体 → 邮件分类助手」。无需绑定即可使用文本试分类。不要在试分类中粘贴真实敏感邮件，试分类会写入普通运行记录。

## 连接个人 Gmail

推荐使用 [Google 授权](https://developers.google.com/identity/oauth2/web/guides/use-token-model)。本机部署需使用自己的 Google Cloud 项目。

1. 在 [Google Cloud](https://console.cloud.google.com/apis/library/gmail.googleapis.com) 创建或选择项目并启用 Gmail API。
2. 打开 [Google Auth Platform](https://console.cloud.google.com/auth/overview)，设置应用名称、支持邮箱、受众和联系邮箱。个人测试选择外部受众和测试状态，在测试用户名单加入本人的 Gmail。添加 gmail.readonly 和 gmail.send 两项范围。
3. [创建 OAuth 客户端](https://console.cloud.google.com/auth/clients)，类型为 Web 应用。已获授权的 JavaScript 来源填写工作台显示的来源，例如 `http://127.0.0.1:15173`，不加路径或末尾斜线。开发环境另加 `http://127.0.0.1:5173`。
4. 在「Google 授权」输入 Gmail 和 Web 客户端 ID，点击授权并同步，在弹窗中用同一账号同意读取与发送两项权限。无需客户端密钥。令牌过期后需重新授权。

也可使用 [Google 应用专用密码](https://support.google.com/accounts/answer/185833?hl=zh-Hans)。开启两步验证后，在 [Google 账号](https://myaccount.google.com/apppasswords) 为 FlowMind 创建专用密码，仅在本机连接表单输入。不要提供账号登录密码。需能通过 TLS 连接 [Gmail 收发服务器](https://developers.google.com/workspace/gmail/imap/imap-smtp) 的 IMAP 993 与 SMTP 465 端口。连接检查不发送测试信。部分账号不支持应用专用密码。

## 邮件处理范围

- 每次同步只读 INBOX 最新 20 封，不更改 Gmail 标签和已读状态。不会读取 Gmail 垃圾箱列表。HTML 转为文本，不向大模型传递来信。正文仅展示最多 4000 个字符，附件不展示。IMAP 对大于 512 KiB 的邮件只取信头。HTTPS 大响应受大小限制。
- 使用分类节点草稿的优先关键词，先匹配风险短语，再判断优先级。仅作辅助分类，不能保证识别全部诈骗或钓鱼信息。误判可在 Gmail 中直接处理。草稿为可编辑的模板。
- 手动回复前确认目标地址。遇到本人邮件、退信、群发标记、发件与回复地址不一致等情形会拦截。断开时不再发起新的同步，已提交给邮件服务的发送无法撤回。
- 自动回复默认关闭。每次只允许指定一个地址。开启时重新建立基线，前台收件箱每 60 秒同步，手动同步也会触发。仅考虑开启后 30 分钟窗口内新到的直发邮件，要求有 Gmail 的 DMARC 通过标记、完整正文和邮件 ID，跳过会话续信和风险来信。每批最多回复一封，余下邮件人工处理。离开页面不会在后台轮询。不要用于无人值守的服务承诺。
- 连接凭据、已同步内容和规则暂存于 Java 进程内，按登录会话隔离，退出、断开或连续 30 分钟未同步会失效。数据库只保存去重摘要、时间和发送状态。发送结果不明时禁止重复提交，请核对 Gmail 已发送邮件。彻底撤销访问需在 Google 账号中移除授权或删除应用专用密码。
- 接口与模拟邮件测试见 PermissionsTest，覆盖账号隔离、重复同步、自动通知、疑似垃圾、域名验证与正文解析。真实邮箱验收需账号持有人授权，先保持自动回复关闭，核对收件与草稿，再使用明确同意收信的测试地址验证发件。
