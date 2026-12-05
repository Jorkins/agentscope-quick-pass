/*
 * AgentScope 快速通关系列 · 第 11 关 Demo
 * 发布版依赖口径：agentscope 2.0.3
 */
package io.agentscope.demo.ticket;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.state.JsonFileAgentStateStore;
import io.agentscope.core.message.UserMessage;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.memory.compaction.CompactionConfig;
import io.agentscope.harness.agent.memory.compaction.ToolResultEvictionConfig;
import java.nio.file.Paths;
import java.util.List;

public class TicketCompactionAgent {

    // HarnessAgent 开启上下文压缩 + 大工具结果卸载 + 状态持久化
    private static final HarnessAgent AGENT = HarnessAgent.builder()
            .name("ticket-assistant")
            .agentId("ticket-assistant")
            .sysPrompt("你是工单助手。请用中文回答，简洁友好。")
            .model("dashscope:qwen-plus")
            .workspace(Paths.get(".agentscope/workspace"))
            .stateStore(new JsonFileAgentStateStore(Paths.get(".agentscope/state")))
            .compaction(CompactionConfig.builder()
                    .triggerMessages(30)
                    .keepMessages(10)
                    .build())
            .toolResultEviction(ToolResultEvictionConfig.defaults())
            .enableMetaTool(true)
            .maxIters(10)
            .build();

    public static void main(String[] args) {
        RuntimeContext ctx = RuntimeContext.builder()
                .sessionId("demo")
                .userId("alice")
                .build();

        try (HarnessAgent agent = AGENT) {
            agent.streamEvents(
                    List.of(new UserMessage("你好，订单 10086 的物流到哪了？")), ctx)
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
}
