/*
 * AgentScope 快速通关系列 · 第 14 关 Demo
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
import io.agentscope.harness.agent.IsolationScope;
import io.agentscope.harness.agent.memory.MemoryConfig;
import io.agentscope.harness.agent.memory.compaction.CompactionConfig;
import io.agentscope.harness.agent.sandbox.impl.docker.DockerFilesystemSpec;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;

public class TicketSandboxAgent {

    // 沙箱：不可信用户输入、奇怪的脚本、可能 rm -rf 的命令都关进沙箱，宿主无感。
    // 同时支持跨调用恢复（快照）与多副本共享（分布式状态 + 远端快照）。
    private static final HarnessAgent AGENT = HarnessAgent.builder()
            .name("ticket-assistant")
            .agentId("ticket-assistant")
            .sysPrompt("你是工单助手。请用中文回答，简洁友好。")
            .model("dashscope:qwen-plus")
            .workspace(Paths.get(".agentscope/workspace"))
            .stateStore(new JsonFileAgentStateStore(Paths.get(".agentscope/state")))
            .filesystem(new DockerFilesystemSpec()
                    .image("ubuntu:24.04")
                    .isolationScope(IsolationScope.USER))   // 同一 userId 的多个 session 共享沙箱
            .memory(MemoryConfig.builder()
                    .flushTrigger(MemoryConfig.FlushTrigger.throttled(Duration.ofMinutes(10)))
                    .build())
            .compaction(CompactionConfig.builder()
                    .triggerMessages(30)
                    .keepMessages(10)
                    .build())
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
                    List.of(new UserMessage("帮我查一下订单 10086 的物流到哪了？")), ctx)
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
