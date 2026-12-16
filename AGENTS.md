# FlowMind 项目协作规范

## GitHub 进度管理

目标仓库为 `m1ngKing/FlowMind`，默认分支为 `main`。按模块和小任务记录进度，不按日期排期。

1. 开工时查看分支、远端进度、工作区变更和对应 Issue。保留用户正在编辑的内容。按需建立可独立验收的 Issue，避免重复。
2. 完成小任务后运行相关测试或核对文档依据。更新 `PROGRESS.md`，只有通过验证的项目才能打勾。学习笔记放在 `docs/`，启动方式和使用范围变化时同步修改 README。
3. 检查差异，只提交本次任务涉及的文件。排除密钥、真实客户信息、本地环境和构建产物。提交说明采用 `feat:`、`fix:`、`docs:`、`test:` 等前缀，写清变化和相关 Issue 编号。
4. 按用户的项目管理委托，将已完成的改动同步到该私有仓库，核对远端提交和本地版本。若本次仅讨论方案或用户指定仅在本地操作，遵照本次要求。遇到远端分歧时核对差异，不强制推送。
5. 验收通过后更新对应 Issue，未完成的保留为开放状态。交付时给出提交链接、验证结果、未完成项和下一步。

## 前端工作流

在本仓库设计、实现、重构或评审页面、组件、交互和可访问性时，优先使用 `$ui-ux-pro-max`。纯后端、数据库或部署任务可跳过。用户当前的明确要求优先。

1. 先说明本次页面服务的用户和主要任务。阅读 [全局设计规范](design-system/flowmind/MASTER.md)，再读取已有的 `design-system/flowmind/pages/<页面名>.md`。页面规范只覆盖明确列出的差异。
2. 按技能的 `SKILL.md` 检索。新页面或整体视觉方向用 `--design-system`，局部体验问题用 `--domain ux` 等对应分类，Vue 实现细节用 `--stack vue`。核对检索结果是否适合中文企业应用。查询中只用通用描述，不包含真实客户数据或密钥。
3. 以项目已确定的规范为准。先比较备选方案，再把选定的全局规则写入 MASTER.md，页面差异写入对应页面文件。保留现有决策，不用生成器强制覆盖。涉及公共组件时同步更新用法和状态。
4. 在 `web/` 下使用 Vue 3、TypeScript、Vite 和现有组件。优先复用设计变量与 SVG 图标。按用户当前要求区分方案讨论、原型和业务实现。
5. 改动可运行的界面后，在 `web/` 执行 `npm run build`。在浏览器验证桌面、窄屏和主要交互，按全局规范检查键盘操作与异常状态。交付时说明验证结果和未验证项。

## 本机检索示例

从项目根目录运行。若系统默认 Python 无效，可直接使用项目虚拟环境。技能仅依赖 Python 3 标准库。

```powershell
$search = Join-Path $HOME '.codex/skills/ui-ux-pro-max/scripts/search.py'
& .\.venv\Scripts\python.exe -X utf8 -B $search 'enterprise workflow automation dashboard' --design-system -p FlowMind --density 8
& .\.venv\Scripts\python.exe -X utf8 -B $search 'dragging movements' --domain ux
& .\.venv\Scripts\python.exe -X utf8 -B $search 'composition API typescript' --stack vue
```

以上命令只输出建议。技能未安装时，说明限制并沿用仓库中的设计规范。
