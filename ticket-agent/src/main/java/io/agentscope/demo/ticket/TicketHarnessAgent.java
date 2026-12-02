/*
 * AgentScope 快速通关系列 · 第 9 关 Demo
 * 发布版依赖口径：agentscope 2.0.3
 * 注意：workspace / memory / compaction / enablePlanMode 等为 Harness 工程外壳能力，
 * 在 2.0.3 发布版中已可用；Plan Mode、子 Agent、沙箱等深度能力为 2.1.0-SNAPSHOT dev，
 * 系列中会单独标注。
 */
package io.agentscope.demo.ticket;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.state.JsonFileAgentStateStore;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.memory.MemoryConfig;
import io.agentscope.harness.agent.memory.compaction.CompactionConfig;
import java.nio.file.Paths;
import java.util.List;

public class TicketHarnessAgent {

    // HarnessAgent 是 ReActAgent 的工程外壳：在推理循环关键时机叠加工作区、记忆、
    // 压缩、Plan Mode 等能力，不改写 core 算法。
    private static final HarnessAgent AGENT = HarnessAgent.builder()
            .name("ticket-assistant")
            .agentId("ticket-assistant")
            .sysPrompt("你是工单助手。请用中文回答，简洁友好。")
            .model("dashscope:qwen-plus")
            .workspace(Paths.get(".agentscope/workspace"))
            .stateStore(new JsonFileAgentStateStore(Paths.get(".agentscope/state")))
            .memory(MemoryConfig.builder()
                    .flushTrigger(MemoryConfig.FlushTrigger.throttled(java.time.Duration.ofMinutes(10)))
                    .build())
            .compaction(CompactionConfig.builder()
                    .triggerMessages(30)
                    .keepMessages(10)
                    .build())
            .enableMetaTool(true)
            .enableTaskList()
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
