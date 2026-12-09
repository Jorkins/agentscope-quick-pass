/*
 * AgentScope 快速通关系列 · 第 15 关 Demo
 * 发布版依赖口径：agentscope 2.0.3
 */
package io.agentscope.demo.ticket;

import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.gateway.GatewayBootstrap;
import io.agentscope.harness.agent.gateway.channel.chatui.ChatUiChannel;
import io.agentscope.harness.agent.gateway.channel.chatui.SendOptions;

public class TicketChannelAgent {

    // 主 agent：工单助手
    private static final HarnessAgent AGENT = HarnessAgent.builder()
            .name("ticket-assistant")
            .agentId("ticket-assistant")
            .sysPrompt("你是工单助手。请用中文回答，简洁友好。")
            .model("dashscope:qwen-plus")
            .enableMetaTool(true)
            .maxIters(10)
            .build();

    // Gateway 负责会话管理、per-session 并发控制、Agent 路由
    private static final GatewayBootstrap GW = GatewayBootstrap.builder()
            .agent("main", AGENT)
            .build();

    private static final ChatUiChannel CHAT = GW.chatUiChannel();

    public static void main(String[] args) {
        // 用户 A，会话 s1
        Msg r1 = CHAT.send(SendOptions.of("alice", "s1"), "你好，订单 10086 的物流到哪了？").block();
        System.out.println("[Alice/s1] " + r1.getTextContent());

        // 用户 B，会话 s1（不同用户，状态隔离）
        Msg r2 = CHAT.send(SendOptions.of("bob", "s1"), "你好，我是 Bob").block();
        System.out.println("[Bob/s1] " + r2.getTextContent());

        // 用户 A，会话 s1 续上对话（相同 userId+sessionId，状态能读回）
        Msg r3 = CHAT.send(SendOptions.of("alice", "s1"), "我刚才问了什么？").block();
        System.out.println("[Alice/s1 recall] " + r3.getTextContent());

        // 用户 A，会话 s2（新会话，不知道 s1 内容）
        Msg r4 = CHAT.send(SendOptions.of("alice", "s2"), "我刚才问了什么？").block();
        System.out.println("[Alice/s2 recall] " + r4.getTextContent());

        // 流式事件（SSE 友好）
        CHAT.sendStream(SendOptions.of("alice", "s1"), "帮我催一下这个订单")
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
    }
}
