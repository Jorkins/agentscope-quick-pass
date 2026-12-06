/*
 * AgentScope 快速通关系列 · 第 12 关 Demo
 * 发布版依赖口径：agentscope 2.0.3
 */
package io.agentscope.demo.ticket;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.UserMessage;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.subagent.SubagentDeclaration;
import io.agentscope.harness.agent.subagent.WorkspaceMode;
import java.nio.file.Paths;
import java.util.List;

public class TicketSubagentAgent {

    // 主 agent：工单助手，带工作区、状态持久化，并声明两个子 agent
    private static final HarnessAgent AGENT = HarnessAgent.builder()
            .name("ticket-assistant")
            .agentId("ticket-assistant")
            .sysPrompt("你是工单助手。请用中文回答，简洁友好。遇到需要专门处理的任务，可委派给子 agent。")
            .model("dashscope:qwen-plus")
            .workspace(Paths.get(".agentscope/workspace"))
            .subagent(SubagentDeclaration.builder()
                    .name("logistics-expert")
                    .description("物流专家，负责查询和追踪订单物流信息")
                    .workspaceMode(WorkspaceMode.ISOLATED)
                    .model("dashscope:qwen-plus")
                    .build())
            .subagent(SubagentDeclaration.builder()
                    .name("refund-expert")
                    .description("退款专家，负责处理订单退款和状态变更审批")
                    .workspaceMode(WorkspaceMode.ISOLATED)
                    .model("dashscope:qwen-plus")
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
