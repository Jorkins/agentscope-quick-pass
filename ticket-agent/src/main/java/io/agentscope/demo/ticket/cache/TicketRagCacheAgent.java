/*
 * AgentScope 快速通关系列 · 第 24 关 Demo
 * 发布版依赖口径：agentscope-extensions-rag-dify 2.1.0-SNAPSHOT（dev/research）
 * 注意：Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
package io.agentscope.demo.ticket.cache;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.SystemMessage;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.middleware.AgentInput;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.rag.Knowledge;
import io.agentscope.core.rag.model.Document;
import io.agentscope.core.rag.model.DocumentMetadata;
import io.agentscope.core.rag.model.RetrieveConfig;
import io.agentscope.core.rag.integration.dify.DifyKnowledge;
import io.agentscope.core.rag.integration.dify.DifyRAGConfig;
import io.agentscope.core.rag.integration.dify.exception.DifyApiException;
import io.agentscope.core.rag.integration.dify.exception.DifyAuthException;
import io.agentscope.core.tool.Toolkit;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.concurrent.atomic.AtomicLong;
import reactor.core.publisher.Flux;

/**
 * 第 24 关 Demo：RAG 检索缓存与降级策略。
 * <p>
 * 在中间件层为 Dify 知识库检索增加本地缓存与失败降级：
 * <ol>
 *   <li>缓存命中：直接返回缓存的检索结果，跳过 Dify API 调用，降低延迟与 Token 消耗。</li>
 *   <li>缓存未命中：调用 Dify 检索，将结果写入缓存，供后续请求复用。</li>
 *   <li>检索失败降级：根据 {@link DifyApiException} 的错误类型（客户端错误/服务器错误/限流/认证失败）
 *       返回不同的兜底内容，避免 Agent 推理中断。</li>
 * </ol>
 * 中间件通过 {@link ReActAgent.Builder#middleware(MiddlewareBase)} 注册，{@code order()} 值越大越靠外，
 * 建议缓存中间件注册在外层（先检查缓存），检索/降级逻辑在内层。
 * <p>
 * Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
public class TicketRagCacheAgent {

    private static final DifyKnowledge KNOWLEDGE;
    private static final Toolkit TOOLKIT = new Toolkit();
    private static final RagCacheMiddleware CACHE_MW;
    private static final ReActAgent AGENT;

    // 缓存默认 TTL：5 分钟
    private static final long DEFAULT_TTL_MS = Duration.ofMinutes(5).toMillis();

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
        CACHE_MW = new RagCacheMiddleware(KNOWLEDGE);

        // 缓存中间件注册在外层（order=20，先检查缓存）
        AGENT =
                ReActAgent.builder()
                        .name("ticket-rag-cache-agent")
                        .sysPrompt(
                                "你是工单助手。回答时优先基于【知识库上下文】中的文档；"
                                        + "若上下文标注为缓存命中，说明内容来自本地缓存，"
                                        + "如信息可能过时，请在回答中提示用户确认。")
                        .model("dashscope:qwen-plus")
                        .toolkit(TOOLKIT)
                        .middleware(CACHE_MW)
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
            // 第一次请求：缓存未命中，调用 Dify 检索并写入缓存
            System.out.println("=== 第 1 次请求（缓存未命中）===");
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

            System.out.println("\n\n=== 第 2 次请求（缓存命中）===");
            // 第二次请求：缓存命中，直接返回缓存结果，不再调用 Dify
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

            // 打印缓存统计
            System.out.println("\n\n=== 缓存统计 ===");
            System.out.println("命中数：" + CACHE_MW.getHitCount());
            System.out.println("未命中数：" + CACHE_MW.getMissCount());
            System.out.println("命中率：" + String.format("%.2f%%", CACHE_MW.getHitRate() * 100));
        }

        System.out.println(
                "\n[全部完成] RAG 检索缓存与降级策略第 24 关 Demo 结束。");
    }

    /**
     * RAG 检索缓存与降级中间件：在 {@code onAgent} 阶段完成缓存查询、Dify 检索、
     * 失败降级与缓存写入，将结果作为 {@link SystemMessage} 注入输入上下文。
     */
    public static class RagCacheMiddleware implements MiddlewareBase {

        private final Knowledge knowledge;
        private final ConcurrentMap<String, CacheEntry> cache = new ConcurrentHashMap<>();
        private final AtomicLong hitCount = new AtomicLong(0);
        private final AtomicLong missCount = new AtomicLong(0);

        public RagCacheMiddleware(Knowledge knowledge) {
            this.knowledge = knowledge;
        }

        @Override
        public int order() {
            return 20;
        }

        @Override
        public Flux<AgentEvent> onAgent(
                Agent agent,
                RuntimeContext ctx,
                AgentInput input,
                Function<AgentInput, Flux<AgentEvent>> next) {

            List<Msg> msgs = new ArrayList<>(input.msgs());
            String lastUserQuery = extractLastUserQuery(msgs);

            String ragContext;
            boolean cacheHit = false;

            if (lastUserQuery != null && !lastUserQuery.isBlank()) {
                String cacheKey = buildCacheKey(lastUserQuery);
                CacheEntry entry = cache.get(cacheKey);
                Instant now = Instant.now();

                if (entry != null && now.isBefore(entry.expireAt)) {
                    // 缓存命中
                    cacheHit = true;
                    hitCount.incrementAndGet();
                    ragContext = formatCacheContext(entry.documents, true);
                } else {
                    // 缓存未命中，调用 Dify 检索
                    missCount.incrementAndGet();
                    ragContext = retrieveAndFormat(lastUserQuery, cacheKey);
                }
            } else {
                ragContext = "";
            }

            if (ragContext != null && !ragContext.isBlank()) {
                List<Msg> newMsgs = new ArrayList<>();
                newMsgs.add(
                        new SystemMessage(
                                "【知识库上下文】"
                                        + (cacheHit ? " [缓存命中]" : "")
                                        + "\n"
                                        + ragContext));
                newMsgs.addAll(msgs);
                input = new AgentInput(newMsgs);
            }

            return next.apply(input);
        }

        /** 调用 Dify 检索，失败时做降级，成功后写入缓存。 */
        private String retrieveAndFormat(String query, String cacheKey) {
            try {
                List<Document> docs =
                        knowledge
                                .retrieve(
                                        query,
                                        RetrieveConfig.builder()
                                                .limit(5)
                                                .scoreThreshold(0.5)
                                                .build())
                                .block(Duration.ofSeconds(30));

                // 写入缓存
                cache.put(
                        cacheKey,
                        new CacheEntry(
                                docs != null ? docs : List.of(),
                                Instant.now().plusMillis(DEFAULT_TTL_MS)));

                return formatCacheContext(docs, false);
            } catch (DifyAuthException e) {
                // 认证失败：不降级，返回明确错误，提示检查 API Key
                return "[知识库认证失败：" + e.getMessage() + "]";
            } catch (DifyApiException e) {
                if (e.isRateLimitError() || e.isServerError()) {
                    // 限流或服务器错误：降级到兜底内容
                    return "[知识库暂时不可用（" + e.getStatusCode() + "），请稍后重试]";
                }
                // 其他客户端错误：返回错误信息，不静默降级
                return "[知识库检索失败：" + e.getMessage() + "]";
            } catch (Exception e) {
                // 未知异常：降级到兜底内容
                return "[知识库检索异常：" + e.getMessage() + "]";
            }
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

        private String buildCacheKey(String query) {
            return query.trim().toLowerCase();
        }

        private String formatCacheContext(List<Document> docs, boolean cacheHit) {
            if (docs == null || docs.isEmpty()) {
                return "知识库中未检索到相关文档。";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < docs.size(); i++) {
                Document d = docs.get(i);
                DocumentMetadata meta = d.getMetadata();
                sb.append(
                        String.format(
                                "[文档%d] %s%n  来源：%s；相关性得分：%s%n",
                                i + 1,
                                meta.getContentText(),
                                meta.getPayloadValue("source"),
                                d.getScore() == null ? "N/A" : String.format("%.3f", d.getScore())));
            }
            return sb.toString();
        }

        /** 缓存统计访问器（供演示用）。 */
        public long getHitCount() {
            return hitCount.get();
        }

        public long getMissCount() {
            return missCount.get();
        }

        public double getHitRate() {
            long total = hitCount.get() + missCount.get();
            return total == 0 ? 0.0 : (double) hitCount.get() / total;
        }

        /** 缓存条目。 */
        private static final class CacheEntry {
            final List<Document> documents;
            final Instant expireAt;

            CacheEntry(List<Document> documents, Instant expireAt) {
                this.documents = documents;
                this.expireAt = expireAt;
            }
        }
    }
}
