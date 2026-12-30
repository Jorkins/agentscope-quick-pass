/*
 * AgentScope 快速通关系列 · 实战特刊 Demo
 */
package io.agentscope.demo.a2uiweb.config;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.demo.a2uiweb.tool.TicketOrderCardTool;
import io.agentscope.extensions.a2ui.A2uiConfig;
import io.agentscope.extensions.a2ui.A2uiMiddleware;
import io.agentscope.extensions.model.dashscope.DashScopeChatModel;
import io.agentscope.extensions.model.dashscope.formatter.DashScopeChatFormatter;
import io.agentscope.spring.boot.agui.common.AguiAgentRegistryCustomizer;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * A2UI 实战配置：注册一个挂载 A2uiMiddleware 的工单 Agent。
 *
 * <p>关键点：
 * <ul>
 *   <li>A2uiMiddleware 以中间件形式注册，自动安装 a2ui_render / ask_user_question 工具</li>
 *   <li>Agent 只需自然语言描述界面，不手写组件 JSON</li>
 *   <li>同时注册一个 Tool-over-A2UI 的确定性卡片工具作为对照</li>
 * </ul>
 */
@Configuration
public class A2uiAgentConfig {

    @Bean
    public AguiAgentRegistryCustomizer a2uiAgentRegistryCustomizer() {
        return registry -> {
            // 工厂模式：每次请求拿到新 Agent 实例，避免会话状态串扰
            registry.registerFactory("ticket-a2ui", this::createTicketA2uiAgent);
            System.out.println("[A2UI Demo] Registered agent: ticket-a2ui");
            System.out.println("[A2UI Demo] POST /agui/run  (default agentId=ticket-a2ui)");
            System.out.println("[A2UI Demo] POST /agui/run/ticket-a2ui");
        };
    }

    private Agent createTicketA2uiAgent() {
        String apiKey = System.getenv("DASHSCOPE_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "DASHSCOPE_API_KEY environment variable is required.");
        }

        // 1) A2UI 配置：限制组件数与渲染超时；ask_user_question 默认走 A2UI 表单
        A2uiConfig a2uiConfig =
                A2uiConfig.builder()
                        .maxComponents(20)
                        .renderTimeout(Duration.ofSeconds(60))
                        .askUserQuestionA2ui(true)
                        .returnDirect(false) // 渲染后允许模型继续补充文字说明
                        .appendPreference("使用简洁卡片布局，关键信息放在顶部。")
                        .build();

        // 2) 模型（主模型同时作为渲染子 Agent 的默认模型）
        DashScopeChatModel model =
                DashScopeChatModel.builder()
                        .apiKey(apiKey)
                        .modelName("qwen-plus")
                        .stream(true)
                        .formatter(new DashScopeChatFormatter())
                        .build();

        // 3) 业务工具：Tool-over-A2UI 确定性卡片（对照 a2ui_render 动态渲染）
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new TicketOrderCardTool());

        // 4) 组装 Agent：挂载 A2uiMiddleware，中间件会自动注册 a2ui_render / ask_user_question
        return ReActAgent.builder()
                .name("ticket-a2ui-agent")
                .sysPrompt(
                        """
                        你是 TicketAgent 工单助手，擅长用结构化界面展示信息。

                        规则：
                        - 当用户要求“展示/查看/汇报”工单或订单信息时，调用 a2ui_render 生成结构化界面。
                        - 当需要用户确认金额、原因、审批意见等信息时，调用 ask_user_question 收集输入。
                        - 如果用户明确指定订单号并要求固定格式订单卡片，可调用 show_order_card 工具。
                        - 界面渲染完成后，用一句话简要说明即可，不要重复输出 JSON。
                        """)
                .model(model)
                .toolkit(toolkit)
                .middleware(new A2uiMiddleware(a2uiConfig))
                .enableMetaTool(true)
                .maxIters(10)
                .build();
    }
}
