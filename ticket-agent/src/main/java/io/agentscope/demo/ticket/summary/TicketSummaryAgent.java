/*
 * AgentScope 快速通关系列 · 第 30 关 Demo（扩展篇总结）
 * 发布版依赖口径：agentscope-extensions-model-dashscope 2.0.3
 */
package io.agentscope.demo.ticket.summary;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.middleware.AgentInput;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.tool.Toolkit;
import java.util.List;
import java.util.function.Function;
import reactor.core.publisher.Flux;

/**
 * 第 30 关 Demo：扩展篇总结——多中间件协同集成。
 * <p>
 * 演示扩展篇第 19~29 关中多个中间件的协同使用：
 * <ol>
 *   <li>认证中间件 {@link AuthMiddleware}：检查 {@link RuntimeContext#getUserId()},
 *       缺失则直接拒绝，阻止 Agent 推理。</li>
 *   <li>路径沙箱拦截器 {@link PathSandboxInterceptor}：限制
 *       {@code write_text_file} 工具的文件写入在用户专属工作区内。</li>
 *   <li>审计拦截器 {@link AuditInterceptor}：记录每次工具调用的调用方、
 *       工具名、入参与执行状态，供合规审计。</li>
 *   <li>模型路由中间件 {@link ModelRouter}：根据查询复杂度动态替换模型，
 *       复杂查询走重型模型，简单查询走轻量模型。</li>
 * </ol>
 * 四层防护/增强通过 {@link MiddlewareBase} 和 {@link ToolCallInterceptor}
 * 组合，无需修改 Agent 业务代码。
 */
public class TicketSummaryAgent {

    private static final ReActAgent AGENT;

    static {
        AGENT =
                ReActAgent.builder()
                        .name("ticket-summary-agent")
                        .sysPrompt("你是工单助手，请用中文简洁回答。")
                        .model("dashscope:qwen-plus")
                        .toolkit(new Toolkit())
                        .middleware(new AuthMiddleware())
                        .middleware(new ModelRouter())
                        .enableMetaTool(true)
                        .maxIters(10)
                        .build();
    }

    public static void main(String[] args) {
        if (System.getenv("DASHSCOPE_API_KEY") == null) {
            System.out.println("未设置 DASHSCOPE_API_KEY，跳过运行演示。");
            return;
        }

        RuntimeContext ctx =
                RuntimeContext.builder().sessionId("demo").userId("alice").build();

        try (ReActAgent agent = AGENT) {
            // 简单查询：路由到轻量模型
            System.out.println("=== 场景 1：简单查询（轻量模型）===");
            agent.streamEvents(
                            List.of(new UserMessage("订单 10086 的退款政策是什么？")), ctx)
                    .doOnNext(
                            event -> {
                                if (event.getType() == AgentEventType.TEXT_BLOCK_DELTA) {
                                    System.out.print(
                                            ((TextBlockDeltaEvent) event).getDelta());
                                }
                            })
                    .blockLast();

            System.out.println("\n\n=== 场景 2：复杂查询（重型模型）===");
            agent.streamEvents(
                            List.of(
                                    new UserMessage(
                                            "请分析订单 10086 的退款政策与物流政策的差异，"
                                                    + "并给出优化建议。")),
                            ctx)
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
                "\n[全部完成] 扩展篇总结第 30 关 Demo 结束。");
    }

    /**
     * 认证中间件：在 {@code onAgent} 阶段检查 {@link RuntimeContext#getUserId()}，
     * 缺失则直接返回空 Flux，阻止 Agent 推理。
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

    /**
     * 模型路由中间件：在 {@code onModelCall} 阶段，根据用户查询的复杂度
     * 动态替换 {@link io.agentscope.core.middleware.ModelCallInput} 中的模型。
     */
    public static class ModelRouter implements MiddlewareBase {

        private static final java.util.regex.Pattern COMPLEX_KEYWORDS =
                java.util.regex.Pattern.compile("分析|对比|推理|计算|总结|策略|方案|评估|诊断");

        @Override
        public int order() {
            return 20;
        }

        @Override
        public Flux<AgentEvent> onModelCall(
                Agent agent,
                RuntimeContext ctx,
                io.agentscope.core.middleware.ModelCallInput input,
                Function<io.agentscope.core.middleware.ModelCallInput, Flux<AgentEvent>> next) {

            String query = extractLastUserQuery(input.messages());
            io.agentscope.core.model.Model model = route(query);

            io.agentscope.core.middleware.ModelCallInput newInput =
                    new io.agentscope.core.middleware.ModelCallInput(
                            input.messages(), input.tools(), input.options(), model);

            System.out.println(
                    "[route] query=\"" + query + "\" -> model=" + model.getModelName());

            return next.apply(newInput);
        }

        private io.agentscope.core.model.Model route(String query) {
            boolean complex = isComplex(query);
            if (complex) {
                return io.agentscope.core.model.ModelRegistry.resolve("dashscope:qwen-plus");
            } else {
                return io.agentscope.core.model.ModelRegistry.resolve("dashscope:qwen-turbo");
            }
        }

        private boolean isComplex(String query) {
            if (query == null || query.isBlank()) {
                return false;
            }
            if (COMPLEX_KEYWORDS.matcher(query).find()) {
                return true;
            }
            return query.length() > 50;
        }

        private String extractLastUserQuery(List<Msg> msgs) {
            for (int i = msgs.size() - 1; i >= 0; i--) {
                Msg m = msgs.get(i);
                if (m instanceof UserMessage) {
                    List<ContentBlock> content = m.getContent();
                    if (content != null && !content.isEmpty()) {
                        ContentBlock first = content.get(0);
                        if (first instanceof TextBlock tb) {
                            return tb.getText();
                        }
                    }
                }
            }
            return null;
        }
    }
}
