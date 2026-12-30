# A2UI Web Demo（实战特刊配套）

AgentScope A2UI 前后端完整实战最小可运行示例：

- 后端：Spring Boot 4 + `agentscope-agui-spring-boot-starter` + `A2uiMiddleware`
- 前端：Vite + React + CopilotKit (`@copilotkit/react-core` + `@copilotkit/a2ui-renderer`)
- 协议：AG-UI SSE（`/agui/run`）+ A2UI envelope（`messages[]` / `a2ui_operations`）

> 注意：A2UI 为 AgentScope 2.1.0-SNAPSHOT 的 dev/research 能力，非 GA。

## 目录

```text
a2ui-web-demo/
  pom.xml
  src/main/java/io/agentscope/demo/a2uiweb/
    A2uiWebDemoApplication.java
    config/A2uiAgentConfig.java        # 注册 ticket-a2ui Agent + A2uiMiddleware
    config/A2uiActivityEnricher.java   # A2UI envelope -> ACTIVITY_SNAPSHOT(a2ui-surface)
    tool/TicketOrderCardTool.java      # Tool-over-A2UI 确定性卡片对照
  frontend/
    src/main.tsx                       # CopilotKit + a2ui catalog
    src/App.tsx                        # CopilotChat 页面
    src/a2ui/catalog.tsx               # Basic Catalog + 自定义组件示例
```

## 前置条件

- JDK 17+
- Maven 3.9+
- Node.js 20+
- 已设置 `DASHSCOPE_API_KEY`
- 本地已安装 AgentScope `2.1.0-SNAPSHOT` 相关模块（至少 `agentscope-extensions-a2ui`、`agentscope-agui-spring-boot-starter`）

## 启动后端

```bash
cd a2ui-web-demo
set DASHSCOPE_API_KEY=your_key   # PowerShell: $env:DASHSCOPE_API_KEY="your_key"
mvn spring-boot:run
```

后端默认监听 `http://localhost:8080`，AG-UI 端点：

- `POST /agui/run`（默认 agentId=`ticket-a2ui`）
- `POST /agui/run/ticket-a2ui`

## 启动前端

```bash
cd a2ui-web-demo/frontend
npm install
npm run dev
```

前端默认监听 `http://localhost:5173`，Vite 会把 `/agui` 代理到 `http://localhost:8080`。

## 演示话术

- `展示订单 10086 的工单概览`（触发 `a2ui_render` 动态渲染）
- `发起退款审批，先确认金额和原因`（触发 `ask_user_question`，A2UI 表单模式）
- `用固定卡片展示订单 10086`（触发 `show_order_card`，Tool-over-A2UI 确定性输出）

## 关键说明

- `A2uiMiddleware` 会自动注册 `a2ui_render` / `ask_user_question` 工具。
- `A2uiActivityEnricher` 监听 `TOOL_CALL_RESULT`，当内容是 A2UI envelope 时，额外发出 `ACTIVITY_SNAPSHOT`（`type=a2ui-surface`，`content.a2ui_operations=messages`），供 CopilotKit A2UI renderer 渲染。
- `ask_user_question` 在 A2UI 模式下会挂起等待用户提交（ToolSuspend/interrupt 语义）；完整的前端恢复交互取决于 AG-UI/CopilotKit 运行时对中断恢复的支持。
