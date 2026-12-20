/*
 * AgentScope 快速通关系列 · 第 23 关 Demo
 * 发布版依赖口径：agentscope-extensions-rag-dify 2.1.0-SNAPSHOT（dev/research）
 * 注意：Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
package io.agentscope.demo.ticket.governance;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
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
import io.agentscope.core.tool.Toolkit;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import reactor.core.publisher.Flux;

/**
 * 第 23 关 Demo：知识库内容治理与版本管理。
 * <p>
 * Dify RAG 插件只负责检索，文档上传/版本控制需走 Dify 平台控制台。本 Demo
 * 演示在**应用层中间件**基于检索返回的文档元数据（payload 中的 status、enabled、
 * hit_count、created_at 等）做内容治理与版本感知检索：
 * <ol>
 *   <li>状态治理：只保留 enabled=true 且 status=available 的文档，剔除禁用/错误文档。</li>
 *   <li>热度分级：按 hit_count 降序排序，热度高的优先注入上下文。</li>
 *   <li>版本标记：根据 created_at 给文档打版本标签（recent/stale/archived），在上下文中
 *       向模型显式标注文档时效性。</li>
 * </ol>
 * 中间件通过 {@link ReActAgent.Builder#middleware(MiddlewareBase)} 注册。
 * <p>
 * Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
public class TicketKnowledgeGovernanceAgent {

    private static final DifyKnowledge KNOWLEDGE;
    private static final Toolkit TOOLKIT = new Toolkit();
    private static final ReActAgent AGENT;

    // 版本分级阈值（天）
    private static final long RECENT_DAYS = 30;
    private static final long STALE_DAYS = 90;

    static {
        DifyRAGConfig config =
                DifyRAGConfig.builder()
                        .apiKey(System.getenv("DIFY_API_KEY"))
                        .datasetId(System.getenv("DIFY_DATASET_ID"))
                        .apiBaseUrl(System.getenv("DIFY_BASE_URL"))
                        .retrievalMode(
                                io.agentscope.core.rag.integration.dify.RetrievalMode.HYBRID_SEARCH)
                        .topK(10)
                        .scoreThreshold(0.5)
                        .build();
        KNOWLEDGE = DifyKnowledge.builder().config(config).build();

        // 注册内容治理中间件：在 Agent 推理前检索并治理知识库内容
        AGENT =
                ReActAgent.builder()
                        .name("ticket-governance-agent")
                        .sysPrompt(
                                "你是工单助手。回答时优先基于【知识库上下文】中的文档，"
                                        + "注意文档的版本标签（recent/stale/archived），优先引用"
                                        + "recent 版本文档；若仅有 archived 文档，需在回答中说明"
                                        + "信息可能已过时。")
                        .model("dashscope:qwen-plus")
                        .toolkit(TOOLKIT)
                        .middleware(new KnowledgeGovernanceMiddleware(KNOWLEDGE))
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
                            List.of(
                                    new UserMessage(
                                            "订单 10086 的退款政策是什么？")),
                            ctx)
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

        System.out.println(
                "\n[全部完成] 知识库内容治理与版本管理第 23 关 Demo 结束。");
    }

    /**
     * 知识库内容治理中间件：在 {@code onAgent} 阶段检索知识库，基于文档元数据
     * 做治理过滤与版本标记，将治理后的结果作为 {@link SystemMessage} 注入输入上下文。
     */
    public static class KnowledgeGovernanceMiddleware implements MiddlewareBase {

        private final Knowledge knowledge;

        public KnowledgeGovernanceMiddleware(Knowledge knowledge) {
            this.knowledge = knowledge;
        }

        @Override
        public int order() {
            return 10;
        }

        @Override
        public Flux<AgentEvent> onAgent(
                Agent agent,
                RuntimeContext ctx,
                AgentInput input,
                Function<AgentInput, Flux<AgentEvent>> next) {

            List<Msg> msgs = new ArrayList<>(input.msgs());
            String lastUserQuery = extractLastUserQuery(msgs);

            String governanceContext;
            if (lastUserQuery != null && !lastUserQuery.isBlank()) {
                try {
                    List<Document> docs =
                            knowledge
                                    .retrieve(
                                            lastUserQuery,
                                            RetrieveConfig.builder()
                                                    .limit(10)
                                                    .scoreThreshold(0.5)
                                                    .build())
                                    .block(Duration.ofSeconds(30));
                    governanceContext = governDocuments(docs);
                } catch (Exception e) {
                    governanceContext = "[知识库检索失败：" + e.getMessage() + "]";
                }
            } else {
                governanceContext = "";
            }

            if (governanceContext != null && !governanceContext.isBlank()) {
                List<Msg> newMsgs = new ArrayList<>();
                newMsgs.add(new SystemMessage("【知识库上下文（已治理）】\n" + governanceContext));
                newMsgs.addAll(msgs);
                input = new AgentInput(newMsgs);
            }

            return next.apply(input);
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

        /**
         * 对检索到的文档做治理：状态过滤、热度排序、版本标记。
         */
        private String governDocuments(List<Document> docs) {
            if (docs == null || docs.isEmpty()) {
                return "知识库中未检索到相关文档。";
            }

            Instant now = Instant.now();

            List<GovernedDoc> governed = new ArrayList<>();
            for (Document doc : docs) {
                DocumentMetadata meta = doc.getMetadata();
                Map<String, Object> payload = meta.getPayload();
                String status = String.valueOf(payload.getOrDefault("status", "unknown"));
                Boolean enabled = (Boolean) payload.getOrDefault("enabled", false);
                Integer hitCount = (Integer) payload.getOrDefault("hit_count", 0);
                Long createdAt = (Long) payload.getOrDefault("created_at", 0L);
                String docName = extractDocName(payload);

                // 状态治理：只保留 enabled 且 status=available 的文档
                if (!Boolean.TRUE.equals(enabled) || !"available".equalsIgnoreCase(status)) {
                    continue;
                }

                // 版本分级
                String versionTag = versionTag(createdAt, now);

                governed.add(
                        new GovernedDoc(
                                meta.getContentText(),
                                docName,
                                doc.getScore(),
                                hitCount,
                                versionTag,
                                createdAt));
            }

            if (governed.isEmpty()) {
                return "知识库中未检索到可用（enabled 且 status=available）的文档。";
            }

            // 热度分级：按 hit_count 降序，同热度按 created_at 降序（新的优先）
            governed.sort(
                    Comparator.comparing((GovernedDoc g) -> g.hitCount, Comparator.reverseOrder())
                            .thenComparing(g -> g.createdAt, Comparator.reverseOrder()));

            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < governed.size(); i++) {
                GovernedDoc g = governed.get(i);
                sb.append(
                        String.format(
                                "[文档%d][%s] %s%n  来源：%s；相关性得分：%s；访问热度：%s；创建时间：%s%n",
                                i + 1,
                                g.versionTag,
                                g.content,
                                g.docName,
                                g.score == null ? "N/A" : String.format("%.3f", g.score),
                                g.hitCount,
                                formatTime(g.createdAt)));
            }
            return sb.toString();
        }

        private String versionTag(Long createdAt, Instant now) {
            if (createdAt == null) {
                return "unknown";
            }
            long ageDays =
                    Duration.between(Instant.ofEpochMilli(createdAt), now).toDays();
            if (ageDays <= RECENT_DAYS) {
                return "recent";
            }
            if (ageDays <= STALE_DAYS) {
                return "stale";
            }
            return "archived";
        }

        private String extractDocName(Map<String, Object> payload) {
            Object document = payload.get("document");
            if (document instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> docInfo = (Map<String, Object>) document;
                Object name = docInfo.get("name");
                if (name != null) {
                    return String.valueOf(name);
                }
            }
            return "未知文档";
        }

        private String formatTime(Long epochMillis) {
            if (epochMillis == null) {
                return "未知";
            }
            return DateTimeFormatter.ISO_LOCAL_DATE_TIME
                    .withZone(ZoneId.systemDefault())
                    .format(Instant.ofEpochMilli(epochMillis));
        }

        /** 治理后的文档视图。 */
        private static final class GovernedDoc {
            final String content;
            final String docName;
            final Double score;
            final Integer hitCount;
            final String versionTag;
            final Long createdAt;

            GovernedDoc(
                    String content,
                    String docName,
                    Double score,
                    Integer hitCount,
                    String versionTag,
                    Long createdAt) {
                this.content = content;
                this.docName = docName;
                this.score = score;
                this.hitCount = hitCount;
                this.versionTag = versionTag;
                this.createdAt = createdAt;
            }
        }
    }
}
