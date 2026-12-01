/*
 * AgentScope 快速通关系列 · 第 8 关 Demo
 * 发布版依赖口径：agentscope 2.0.3
 */
package io.agentscope.demo.ticket;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import java.util.List;

public class TicketStateAgent {

    // 单实例无状态引擎：所有 per-session 可变数据都在 AgentState 里，
    // 以 (userId, sessionId) 寻址，Agent 实例本身不绑定固定会话。
    private static final ReActAgent AGENT = ReActAgent.builder()
            .name("ticket-assistant")
            .sysPrompt("你是工单助手。请用中文回答，简洁友好。")
            .model("dashscope:qwen-plus")
            .maxIters(10)
            .build();

    public static void main(String[] args) {
        // alice 会话 s1
        RuntimeContext aliceS1 = RuntimeContext.builder()
                .sessionId("s1").userId("alice").build();
        // alice 会话 s2（同一用户，不同会话，状态隔离）
        RuntimeContext aliceS2 = RuntimeContext.builder()
                .sessionId("s2").userId("alice").build();
        // bob 会话 s1（不同用户，同一会话名，状态隔离）
        RuntimeContext bobS1 = RuntimeContext.builder()
                .sessionId("s1").userId("bob").build();

        try (ReActAgent agent = AGENT) {
            // alice 在 s1 自我介绍
            Msg r1 = agent.call(
                    List.of(new UserMessage("你好，我叫 Alice，我在查订单 10086")), aliceS1).block();
            System.out.println("[Alice/s1] " + r1.getTextContent());

            // bob 在 s1 自我介绍（不同用户，状态完全隔离）
            Msg r2 = agent.call(
                    List.of(new UserMessage("你好，我叫 Bob")), bobS1).block();
            System.out.println("[Bob/s1] " + r2.getTextContent());

            // alice 在 s1 续上对话（相同 userId+sessionId，状态能读回）
            Msg r3 = agent.call(
                    List.of(new UserMessage("我刚才提到的订单号是多少？")), aliceS1).block();
            System.out.println("[Alice/s1 recall] " + r3.getTextContent());

            // alice 在 s2 是新会话，不知道 s1 的内容
            Msg r4 = agent.call(
                    List.of(new UserMessage("我刚才提到的订单号是多少？")), aliceS2).block();
            System.out.println("[Alice/s2 recall] " + r4.getTextContent());
        }
    }
}
