import { CopilotChat } from "@copilotkit/react-core/v2";
import "@copilotkit/react-core/v2/styles.css";

export default function App() {
  return (
    <main className="page">
      <header className="header">
        <p className="eyebrow">AgentScope Quick Pass · 实战特刊</p>
        <h1>TicketAgent A2UI Workbench</h1>
        <p className="sub">
          后端：Spring Boot + AG-UI Starter + A2uiMiddleware。前端：CopilotKit +
          A2UI Renderer（Basic Catalog）。试试下面的话术：
        </p>
        <ul className="hints">
          <li>展示订单 10086 的工单概览</li>
          <li>发起退款审批，先确认金额和原因</li>
          <li>用固定卡片展示订单 10086（触发 Tool-over-A2UI）</li>
        </ul>
      </header>

      <section className="chat-shell">
        <CopilotChat
          agentId="ticket-a2ui"
          labels={{
            chatInputPlaceholder:
              "输入：展示订单10086的工单概览 / 发起退款审批...",
            welcomeMessageText:
              "我是 TicketAgent。可以用结构化界面展示工单信息，也可以发起需要你确认的退款审批表单。",
          }}
        />
      </section>
    </main>
  );
}
