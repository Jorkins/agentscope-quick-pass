import { CopilotKit } from "@copilotkit/react-core/v2";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import App from "./App";
import { ticketA2uiTheme, ticketCatalog } from "./a2ui/catalog";
import "./styles.css";

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <CopilotKit
      runtimeUrl="/agui/run"
      agent="ticket-a2ui"
      useSingleEndpoint={false}
      showDevConsole={import.meta.env.DEV}
      // 传入 catalog 即激活 A2UI 渲染器（自托管 AG-UI 后端场景）
      a2ui={{ theme: ticketA2uiTheme, catalog: ticketCatalog }}
    >
      <App />
    </CopilotKit>
  </StrictMode>,
);
