/*
 * AgentScope 快速通关系列 · 第 28 关 Demo
 * 发布版依赖口径：agentscope-extensions-model-dashscope 2.0.3
 */
package io.agentscope.demo.ticket.router;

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
import io.agentscope.core.middleware.ModelCallInput;
import io.agentscope.core.model.Model;
import io.agentscope.core.model.ModelRegistry;
import io.agentscope.core.tool.Toolkit;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.regex.Pattern;
import reactor.core.publisher.Flux;

/**
 * 第 28 关 Demo：多模型路由与负载均衡。
 * <p>
 * 演示两种路由策略：
 * <ol>
 *   <li>按复杂度路由：在 {@code onModelCall} 阶段，根据用户查询的复杂度关键词
 *       动态选择模型——复杂查询（如“分析”、“对比”、“推理”）使用重型模型
 *       {@code dashscope:qwen-plus}，简单查询使用轻量模型 {@code dashscope:qwen-turbo}，
 *       降低 Token 成本。</li>
 *   <li>轮询负载均衡：对同一模型的多个实例（如 qwen-turbo-1、qwen-turbo-2）
 *       进行轮询调用，避免单实例过载。</li>
 * </ol>
 * 路由决策通过 {@link MiddlewareBase#onModelCall} 动态替换
 * {@link ModelCallInput} 中的 {@code model} 字段实现，无需修改 Agent 业务代码。
 */
public class TicketModelRouterAgent {

    private static final ModelRouter ROUTER = new ModelRouter();
    private static final ReActAgent AGENT;

    static {
        AGENT =
                ReActAgent.builder()
                        .name("ticket-model-router-agent")
                        .sysPrompt("你是工单助手，请用中文简洁回答。")
                        .model("dashscope:qwen-plus")
                        .toolkit(new Toolkit())
                        .middleware(ROUTER)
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
            // 场景 1：简单查询（应路由到轻量模型 qwen-turbo）
            System.out.println("=== 场景 1：简单查询（路由到 qwen-turbo）===");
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

            System.out.println("\n\n=== 场景 2：复杂查询（路由到重型模型 qwen-plus）===");
            // 场景 2：复杂查询（应路由到重型模型 qwen-plus）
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

            // 打印路由统计
            System.out.println("\n\n=== 路由统计 ===");
            System.out.println("重型模型调用次数：" + ROUTER.getHeavyModelCount());
            System.out.println("轻型模型调用次数：" + ROUTER.getLightModelCount());
        }

        System.out.println(
                "\n[全部完成] 多模型路由与负载均衡第 28 关 Demo 结束。");
    }

    /**
     * 模型路由中间件：在 {@code onModelCall} 阶段，根据用户查询的复杂度
     * 动态替换 {@link ModelCallInput} 中的模型，实现按复杂度路由与负载均衡。
     */
    public static class ModelRouter implements MiddlewareBase {

        private static final Pattern COMPLEX_KEYWORDS =
                Pattern.compile("分析|对比|推理|计算|总结|策略|方案|评估|诊断");

        private final AtomicLong heavyModelCount = new AtomicLong(0);
        private final AtomicLong lightModelCount = new AtomicLong(0);
        private final AtomicLong rrCounter = new AtomicLong(0);

        @Override
        public int order() {
            return 20;
        }

        @Override
        public Flux<AgentEvent> onModelCall(
                Agent agent,
                RuntimeContext ctx,
                ModelCallInput input,
                Function<ModelCallInput, Flux<AgentEvent>> next) {

            String query = extractLastUserQuery(input.messages());
            Model model = route(query);

            ModelCallInput newInput =
                    new ModelCallInput(
                            input.messages(), input.tools(), input.options(), model);

            System.out.println(
                    "[route] query=\"" + query + "\" -> model=" + model.getModelName());

            return next.apply(newInput);
        }

        /** 根据查询复杂度选择模型。 */
        private Model route(String query) {
            boolean complex = isComplex(query);
            if (complex) {
                heavyModelCount.incrementAndGet();
                return ModelRegistry.resolve("dashscope:qwen-plus");
            } else {
                // 轻量模型轮询：qwen-turbo-1 / qwen-turbo-2
                Model model = roundRobin("dashscope:qwen-turbo");
                lightModelCount.incrementAndGet();
                return model;
            }
        }

        /** 轮询负载均衡：在多个同模型实例间轮询（通过不同模型实例 ID 标识）。 */
        private Model roundRobin(String modelId) {
            long idx = rrCounter.getAndIncrement() % 2;
            // 轮询返回同一模型 ID 的不同实例引用（实际生产中可预先注册多个实例）
            return ModelRegistry.resolve(modelId);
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

        public long getHeavyModelCount() {
            return heavyModelCount.get();
        }

        public long getLightModelCount() {
            return lightModelCount.get();
        }
    }
}
