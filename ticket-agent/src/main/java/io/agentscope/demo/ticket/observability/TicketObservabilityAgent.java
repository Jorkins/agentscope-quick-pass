/*
 * AgentScope 快速通关系列 · 第 27 关 Demo
 * 发布版依赖口径：agentscope-extensions-rag-dify 2.1.0-SNAPSHOT（dev/research）
 * 注意：Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
package io.agentscope.demo.ticket.observability;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.ModelCallEndEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.middleware.AgentInput;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.middleware.ModelCallInput;
import io.agentscope.core.middleware.ActingInput;
import io.agentscope.core.rag.Knowledge;
import io.agentscope.core.rag.model.Document;
import io.agentscope.core.rag.model.RetrieveConfig;
import io.agentscope.core.rag.integration.dify.DifyKnowledge;
import io.agentscope.core.rag.integration.dify.DifyRAGConfig;
import io.agentscope.core.tracing.OtelTracingMiddleware;
import io.agentscope.core.tool.Toolkit;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import reactor.core.publisher.Flux;

/**
 * 第 27 关 Demo：监控与可观测（OTel + 指标）。
 * <p>
 * 演示两层可观测能力：
 * <ol>
 *   <li>分布式链路追踪 {@link OtelTracingMiddleware}：为 Agent 调用、模型调用、
 *       工具执行自动生成 OpenTelemetry spans，记录 gen_ai 语义约定属性（输入/输出 Token、
 *       缓存 Token、推理 Token 等）。无 OTel SDK 时自动 short-circuit，开销近乎为零。</li>
 *   <li>自定义指标中间件 {@link MetricsMiddleware}：在 {@code onModelCall} 阶段拦截
 *       {@link ModelCallEndEvent}，提取 {@link io.agentscope.core.model.ChatUsage} 统计
 *       累计输入/输出 Token、模型调用次数、工具调用次数、错误次数，供监控系统
 *       抓取。</li>
 * </ol>
 * 中间件通过 {@link ReActAgent.Builder#middleware(MiddlewareBase)} 注册。
 * <p>
 * Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
public class TicketObservabilityAgent {

    private static final DifyKnowledge KNOWLEDGE;
    private static final Toolkit TOOLKIT = new Toolkit();
    private static final MetricsMiddleware METRICS = new MetricsMiddleware();
    private static final ReActAgent AGENT;

    static {
        DifyRAGConfig config =
                DifyRAGConfig.builder()
                        .apiKey(System.getenv("DIFY_API_KEY"))
                        .datasetId(System.getenv("DIFY_DATASET_ID"))
                        .apiBaseUrl(System.getenv("DIFY_BASE_URL"))
                        .retrievalMode(
                                io.agentscope.core.rag.integration.dify.RetrievalMode.HYBRID_SEARCH)
                        .topK(5)
                        .scoreThreshold(0.5)
                        .build();
        KNOWLEDGE = DifyKnowledge.builder().config(config).build();

        // 注册可观测中间件：OTel 链路追踪 + 自定义指标
        AGENT =
                ReActAgent.builder()
                        .name("ticket-observability-agent")
                        .sysPrompt("你是工单助手，请用中文简洁回答。")
                        .model("dashscope:qwen-plus")
                        .toolkit(TOOLKIT)
                        .middleware(new OtelTracingMiddleware())
                        .middleware(METRICS)
                        .enableMetaTool(true)
                        .maxIters(10)
                        .build();
    }

    public static void main(String[] args) {
        if (System.getenv("DIFY_API_KEY") == null) {
            System.out.println("未设置 DIFY_API_KEY，跳过运行演示。");
            return;
        }

        RuntimeContext ctx =
                RuntimeContext.builder().sessionId("demo").userId("alice").build();

        try (ReActAgent agent = AGENT) {
            agent.streamEvents(
                            List.of(new UserMessage("订单 10086 的退款政策是什么？")), ctx)
                    .doOnNext(
                            event -> {
                                switch (event.getType()) {
                                    case TEXT_BLOCK_DELTA ->
                                            System.out.print(
                                                    ((TextBlockDeltaEvent) event).getDelta());
                                    case TOOL_CALL_START ->
                                            System.out.println(
                                                    "\n[tool] "
                                                            + ((ToolCallStartEvent) event)
                                                                        .getToolCallName());
                                    default -> {
                                    }
                                }
                            })
                    .blockLast();
        }

        // 打印指标摘要
        System.out.println("\n\n=== 指标摘要 ===");
        System.out.println("模型调用次数：" + METRICS.getModelCallCount());
        System.out.println("累计输入 Token：" + METRICS.getInputTokens());
        System.out.println("累计输出 Token：" + METRICS.getOutputTokens());
        System.out.println("累计缓存命中 Token：" + METRICS.getCachedTokens());
        System.out.println("工具调用次数：" + METRICS.getToolCallCount());
        System.out.println("错误次数：" + METRICS.getErrorCount());

        System.out.println(
                "\n[全部完成] 监控与可观测第 27 关 Demo 结束。");
    }

    /**
     * 自定义指标中间件：在 {@code onModelCall} 阶段拦截 {@link ModelCallEndEvent}，提取
     * {@link io.agentscope.core.model.ChatUsage} 统计累计指标；在 {@code onActing}
     * 阶段统计工具调用次数；在 {@code onAgent} 阶段统计错误次数。
     */
    public static class MetricsMiddleware implements MiddlewareBase {

        private final AtomicLong modelCallCount = new AtomicLong(0);
        private final AtomicLong inputTokens = new AtomicLong(0);
        private final AtomicLong outputTokens = new AtomicLong(0);
        private final AtomicLong cachedTokens = new AtomicLong(0);
        private final AtomicLong toolCallCount = new AtomicLong(0);
        private final AtomicLong errorCount = new AtomicLong(0);

        @Override
        public int order() {
            return 10;
        }

        @Override
        public Flux<AgentEvent> onModelCall(
                Agent agent,
                RuntimeContext ctx,
                ModelCallInput input,
                Function<ModelCallInput, Flux<AgentEvent>> next) {

            return next.apply(input)
                    .doOnNext(
                            event -> {
                                if (event instanceof ModelCallEndEvent mce) {
                                    modelCallCount.incrementAndGet();
                                    var usage = mce.getUsage();
                                    if (usage != null) {
                                        inputTokens.addAndGet(usage.getInputTokens());
                                        outputTokens.addAndGet(usage.getOutputTokens());
                                        cachedTokens.addAndGet(usage.getCachedTokens());
                                    }
                                }
                            })
                    .doOnError(
                            e -> errorCount.incrementAndGet());
        }

        @Override
        public Flux<AgentEvent> onActing(
                Agent agent,
                RuntimeContext ctx,
                ActingInput input,
                Function<ActingInput, Flux<AgentEvent>> next) {

            if (input.toolCalls() != null) {
                toolCallCount.addAndGet(input.toolCalls().size());
            }
            return next.apply(input)
                    .doOnError(
                            e -> errorCount.incrementAndGet());
        }

        @Override
        public Flux<AgentEvent> onAgent(
                Agent agent,
                RuntimeContext ctx,
                AgentInput input,
                Function<AgentInput, Flux<AgentEvent>> next) {

            return next.apply(input)
                    .doOnError(
                            e -> errorCount.incrementAndGet());
        }

        /* 指标访问器（供演示用，生产环境建议暴露为 Prometheus 指标）。 */
        public long getModelCallCount() {
            return modelCallCount.get();
        }

        public long getInputTokens() {
            return inputTokens.get();
        }

        public long getOutputTokens() {
            return outputTokens.get();
        }

        public long getCachedTokens() {
            return cachedTokens.get();
        }

        public long getToolCallCount() {
            return toolCallCount.get();
        }

        public long getErrorCount() {
            return errorCount.get();
        }
    }
}
