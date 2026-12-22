/*
 * AgentScope 快速通关系列 · 第 26 关 Demo
 * 发布版依赖口径：agentscope 2.0.3
 */
package io.agentscope.demo.ticket.security;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.middleware.AgentInput;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.tool.Toolkit;
import java.util.List;
import java.util.function.Function;
import reactor.core.publisher.Flux;

/**
 * 第 26 关 Demo：安全与合规。
 * <p>
 * 演示认证中间件 {@link AuthMiddleware}：在 {@code onAgent} 阶段检查
 * {@link RuntimeContext#getUserId()}，缺失则直接拒绝，阻止 Agent 推理。
 * <p>
 * 路径沙箱拦截器与审计拦截器（{@link ToolCallInterceptor}）的完整实现见文章
 * 代码片段，因扩展模块版本差异未在本 Demo 中注册。
 */
public class TicketSecurityAgent {

    private static final ReActAgent AGENT;

    static {
        AGENT =
                ReActAgent.builder()
                        .name("ticket-security-agent")
                        .sysPrompt("你是工单助手，请用中文简洁回答。")
                        .model("dashscope:qwen-plus")
                        .toolkit(new Toolkit())
                        .middleware(new AuthMiddleware())
                        .enableMetaTool(true)
                        .maxIters(10)
                        .build();
    }

    public static void main(String[] args) {
        if (System.getenv("DASHSCOPE_API_KEY") == null) {
            System.out.println("未设置 DASHSCOPE_API_KEY，跳过运行演示。");
            return;
        }

        // 场景 1：有 userId，正常推理
        System.out.println("=== 场景 1：已认证用户（userId=alice）===");
        RuntimeContext authedCtx =
                RuntimeContext.builder().sessionId("demo").userId("alice").build();
        try (ReActAgent agent = AGENT) {
            agent.streamEvents(
                            List.of(new UserMessage("订单 10086 的退款政策是什么？")), authedCtx)
                    .doOnNext(
                            event -> {
                                if (event.getType() == AgentEventType.TEXT_BLOCK_DELTA) {
                                    System.out.print(
                                            ((TextBlockDeltaEvent) event).getDelta());
                                }
                            })
                    .blockLast();
        }

        // 场景 2：无 userId，认证中间件应直接拒绝
        System.out.println("\n\n=== 场景 2：未认证用户（无 userId）===");
        RuntimeContext unauthCtx = RuntimeContext.builder().sessionId("demo").build();
        try (ReActAgent agent = AGENT) {
            agent.streamEvents(
                            List.of(new UserMessage("订单 10086 的退款政策是什么？")), unauthCtx)
                    .doOnNext(
                            event -> {
                                if (event.getType() == AgentEventType.TEXT_BLOCK_DELTA) {
                                    System.out.print(
                                            ((TextBlockDeltaEvent) event).getDelta());
                                }
                            })
                    .blockLast();
        }

        System.out.println(
                "\n[全部完成] 安全与合规第 26 关 Demo 结束。");
    }

    /**
     * 认证中间件：在 {@code onAgent} 阶段检查 {@link RuntimeContext#getUserId()}，
     * 缺失则直接返回空 Flux，不委托给 {@code next}，阻止 Agent 推理。
     */
    public static class AuthMiddleware implements MiddlewareBase {

        @Override
        public int order() {
            return 100;
        }

        @Override
        public Flux<AgentEvent> onAgent(
                Agent agent,
                RuntimeContext ctx,
                AgentInput input,
                Function<AgentInput, Flux<AgentEvent>> next) {

            String userId = ctx == null ? null : ctx.getUserId();
            if (userId == null || userId.isBlank()) {
                System.out.println("[auth] 拒绝：缺少 userId，阻止 Agent 推理。");
                return Flux.empty();
            }
            return next.apply(input);
        }
    }
}
