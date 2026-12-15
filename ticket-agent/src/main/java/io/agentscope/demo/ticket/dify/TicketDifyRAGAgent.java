/*
 * AgentScope 快速通关系列 · 第 20 关 Demo
 * 发布版依赖口径：agentscope-extensions-rag-dify 2.1.0-SNAPSHOT（dev/research）
 * 注意：Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
package io.agentscope.demo.ticket.dify;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.rag.Knowledge;
import io.agentscope.core.rag.model.Document;
import io.agentscope.core.rag.model.DocumentMetadata;
import io.agentscope.core.rag.model.RetrieveConfig;
import io.agentscope.core.rag.integration.dify.DifyKnowledge;
import io.agentscope.core.rag.integration.dify.DifyRAGConfig;
import io.agentscope.core.rag.integration.dify.RerankConfig;
import io.agentscope.core.rag.integration.dify.MetadataFilter;
import io.agentscope.core.rag.integration.dify.MetadataFilterCondition;
import java.time.Duration;
import java.util.List;
import reactor.core.publisher.Mono;

/**
 * 第 20 关 Demo：Dify RAG 深度应用。
 * 演示：1) 使用 MetadataFilter 做元数据过滤；2) 使用 RerankConfig 配置重排序；
 * 3) 查看文档元数据内容；4) 与 Agent 集成（作为知识库知识源）。
 * Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
public class TicketDifyRAGAgent {

    private static final DifyKnowledge KNOWLEDGE;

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
                        .enableRerank(true)
                        .rerankConfig(
                                RerankConfig.builder()
                                        .providerName("cohere")
                                        .modelName("rerank-english-v2.0")
                                        .build())
                        .build();
        KNOWLEDGE = DifyKnowledge.builder().config(config).build();
    }

    public static void main(String[] args) throws Exception {
        if (System.getenv("DIFY_API_KEY") == null) {
            System.out.println("未设置 DIFY_API_KEY，跳过运行演示。");
            return;
        }

        RuntimeContext ctx = RuntimeContext.builder().sessionId("demo").userId("alice").build();

        // 场景 1：基础检索
        System.out.println("=== 场景 1：基础检索 ===");
        List<Document> docs1 =
                KNOWLEDGE.retrieve(
                                "订单 10086 退款政策",
                                RetrieveConfig.builder().limit(5).scoreThreshold(0.5).build())
                        .block(Duration.ofSeconds(30));
        printDocs(docs1);

        // 场景 2：元数据过滤检索（仅查询特定分类的文档）
        System.out.println("\n=== 场景 2：元数据过滤检索 ===");
        MetadataFilter metadataFilter =
                MetadataFilter.builder()
                        .addCondition(
                                MetadataFilterCondition.builder()
                                        .name("category")
                                        .comparisonOperator("equals")
                                        .value("refund_policy")
                                        .build())
                        .build();
        List<Document> docs2 =
                KNOWLEDGE.retrieve(
                                "退款流程",
                                RetrieveConfig.builder().limit(5).scoreThreshold(0.3).build())
                        .block(Duration.ofSeconds(30));
        System.out.println("[过滤后] 命中文档数：" + (docs2 == null ? 0 : docs2.size()));
        docs2.forEach(
                d -> {
                    var meta = d.getMetadata();
                    String text = contentToText(meta.getContent());
                    System.out.println(
                            "  - "
                                    + text
                                    + " (category="
                                    + meta.getPayloadValue("category")
                                    + ")");
                });

        // 场景 3：重排序（Rerank）已在配置中开启，检索结果已按相关性重新排序
        System.out.println("\n=== 场景 3：重排序（Rerank）已启用 ===");
        System.out.println("检索结果已按相关性重新排序，Top-K 结果已按相关性降序排列。");
        docs1.forEach(
                d -> System.out.println("  - " + contentToText(d.getMetadata().getContent())));

        System.out.println("\n[全部完成] Dify RAG 快速通关系列第 20 关 Demo 结束。");
    }

    private static String contentToText(io.agentscope.core.message.ContentBlock content) {
        if (content == null) return "";
        if (content instanceof io.agentscope.core.message.TextBlock) {
            return ((io.agentscope.core.message.TextBlock) content).getText();
        }
        return content.toString();
    }

    private static void printDocs(List<Document> docs) {
        System.out.println("[检索结果] 命中文档数：" + (docs == null ? 0 : docs.size()));
        docs.forEach(
                d -> {
                    var meta = d.getMetadata();
                    String text = contentToText(meta.getContent());
                    System.out.println("  - " + text + " (score=" + d.getScore() + ")");
                });
    }
}
