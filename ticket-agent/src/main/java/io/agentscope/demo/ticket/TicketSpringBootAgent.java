/*
 * AgentScope 快速通关系列 · 第 16 关 Demo
 * 发布版依赖口径：agentscope 2.0.3
 * Spring Boot 生产部署：HarnessAgent + Redis 分布式状态 + Dashboard agent 路由
 */
package io.agentscope.demo.ticket;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.state.JsonFileAgentStateStore;
import io.agentscope.core.message.UserMessage;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.gateway.GatewayBootstrap;
import io.agentscope.harness.agent.gateway.channel.chatui.ChatUiChannel;
import io.agentscope.harness.agent.gateway.channel.chatui.SendOptions;
import io.agentscope.extensions.model.dashscope.DashScopeChatModel;
import io.agentscope.extensions.model.dashscope.formatter.DashScopeChatFormatter;
import java.nio.file.Paths;
import java.util.List;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@SpringBootApplication
public class TicketSpringBootAgent {

    public static void main(String[] args) {
        SpringApplication.run(TicketSpringBootAgent.class, args);
    }

    /** 演示 Spring Boot 环境下手动构建 HarnessAgent（自动配置的 ReActAgent 不包含工作区/状态存储等工程能力）。 */
    @Configuration
    static class AgentConfig {

        @Bean
        public DashScopeChatModel dashscopeModel() {
            return DashScopeChatModel.builder()
                    .apiKey(System.getenv("DASHSCOPE_API_KEY"))
                    .modelName("qwen-plus")
                    .formatter(new DashScopeChatFormatter())
                    .build();
        }

        @Bean
        public HarnessAgent ticketAgent(DashScopeChatModel model) {
            return HarnessAgent.builder()
                    .name("ticket-assistant")
                    .agentId("ticket-assistant")
                    .sysPrompt("你是工单助手。请用中文回答，简洁友好。")
                    .model(model)
                    .workspace(Paths.get(".agentscope/workspace"))
                    .stateStore(new JsonFileAgentStateStore(Paths.get(".agentscope/state")))
                    .enableMetaTool(true)
                    .maxIters(10)
                    .build();
        }

        @Bean
        public GatewayBootstrap gateway(HarnessAgent agent) {
            return GatewayBootstrap.builder()
                    .agent("main", agent)
                    .build();
        }

        @Bean
        public ChatUiChannel chatUiChannel(GatewayBootstrap gateway) {
            return gateway.chatUiChannel();
        }
    }
}

/** 演示通过 Channel 路由发送消息：会话管理、per-session 并发控制、Agent 路由。 */
class TicketChannelDemo {

    public static void demo(ChatUiChannel chat) {
        // 用户 A，会话 s1
        UserMessage msg1 = new UserMessage("你好，订单 10086 的物流到哪了？");
        io.agentscope.core.message.Msg r1 = chat.send(SendOptions.of("alice", "s1"), msg1).block();
        System.out.println("[Alice/s1] " + r1.getTextContent());

        // 用户 B，会话 s1（不同用户，状态隔离）
        io.agentscope.core.message.Msg r2 = chat.send(SendOptions.of("bob", "s1"), "你好，我是 Bob").block();
        System.out.println("[Bob/s1] " + r2.getTextContent());

        // 用户 A，会话 s1 续上对话
        io.agentscope.core.message.Msg r3 = chat.send(SendOptions.of("alice", "s1"), "我刚才问了什么？").block();
        System.out.println("[Alice/s1 recall] " + r3.getTextContent());

        // 用户 A，会话 s2（新会话，不知道 s1 内容）
        io.agentscope.core.message.Msg r4 = chat.send(SendOptions.of("alice", "s2"), "我刚才问了什么？").block();
        System.out.println("[Alice/s2 recall] " + r4.getTextContent());

        // 流式事件（SSE 友好）
        chat.sendStream(SendOptions.of("alice", "s1"), new UserMessage("帮我催一下这个订单"))
                .doOnNext(event -> {
                    switch (event.getType()) {
                        case TEXT_BLOCK_DELTA -> System.out.print(
                                ((TextBlockDeltaEvent) event).getDelta());
                        case TOOL_CALL_START -> System.out.println(
                                "\n[tool] " + ((ToolCallStartEvent) event).getToolCallName());
                        default -> {
                        }
                    }
                })
                .blockLast();

        RuntimeContext ctx = RuntimeContext.builder().sessionId("demo").userId("alice").build();
    }
}
