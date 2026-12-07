/*
 * AgentScope 快速通关系列 · 第 13 关 Demo
 * 发布版依赖口径：agentscope 2.0.3
 * 注意：Plan Mode（.enablePlanMode()）为 2.0.3 发布版中已可用的能力；
 * Durable（Session/Thread/Turn/Run/Step）属于 2.1.0-SNAPSHOT dev/research，
 * 需额外引入 agentscope-durable-adapter-harness-agentscope + 后端扩展，本 Demo
 * 演示 Plan Mode，Durable 仅作架构前瞻，不在本 Demo 中编译。
 */
package io.agentscope.demo.ticket;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.state.JsonFileAgentStateStore;
import io.agentscope.core.message.UserMessage;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.memory.MemoryConfig;
import io.agentscope.harness.agent.memory.compaction.CompactionConfig;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;

public class TicketPlanAgent {

    // Plan Mode：只读思考阶段写计划文件，HITL 后再进入执行阶段
    private static final HarnessAgent AGENT = HarnessAgent.builder()
            .name("ticket-assistant")
            .agentId("ticket-assistant")
            .sysPrompt("你是工单助手。请用中文回答，简洁友好。遇到需要多步处理的工单，先用 Plan Mode 写计划再执行。")
            .model("dashscope:qwen-plus")
            .workspace(Paths.get(".agentscope/workspace"))
            .stateStore(new JsonFileAgentStateStore(Paths.get(".agentscope/state")))
            .memory(MemoryConfig.builder()
                    .flushTrigger(MemoryConfig.FlushTrigger.throttled(Duration.ofMinutes(10)))
                    .build())
            .compaction(CompactionConfig.builder()
                    .triggerMessages(30)
                    .keepMessages(10)
                    .build())
            .enablePlanMode()                      // Plan Mode 三件套
            .planFileDirectory("plans")            // 可选；默认 "plans"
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
                    List.of(new UserMessage("帮我处理订单 10086：先查物流，物流异常就申请退款")), ctx)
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
