/*
 * AgentScope 快速通关系列 · 第 19 关 Demo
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
import java.time.Duration;
import java.util.List;
import reactor.core.publisher.Mono;

/**
 * 第 19 关 Demo：Dify 知识库集成 - 检索演示。
 * 演示：构建 DifyKnowledge 实例，调用 retrieve() 检索知识库文档。
 * Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
public class TicketDifyKnowledgeAgent {

    private static final DifyKnowledge KNOWLEDGE;

    static {
        DifyRAGConfig config =
                DifyRAGConfig.builder()
                        .apiKey(System.getenv("DIFY_API_KEY"))
                        .datasetId(System.getenv("DIFY_DATASET_ID"))
                        .apiBaseUrl(System.getenv("DIFY_BASE_URL"))
                        .retrievalMode(io.agentscope.core.rag.integration.dify.RetrievalMode.HYBRID_SEARCH)
                        .topK(5)
                        .scoreThreshold(0.5)
                        .build();
        KNOWLEDGE = DifyKnowledge.builder().config(config).build();
    }

    public static void main(String[] args) throws Exception {
        if (System.getenv("DIFY_API_KEY") == null) {
            System.out.println("未设置 DIFY_API_KEY，跳过运行演示。");
            return;
        }

        RuntimeContext ctx = RuntimeContext.builder().sessionId("demo").userId("alice").build();

        // 检索知识库
        List<Document> docs =
                KNOWLEDGE.retrieve("订单 10086 退款政策", RetrieveConfig.builder().limit(5).build())
                        .block(Duration.ofSeconds(30));
        System.out.println("[检索结果] 命中文档数：" + (docs == null ? 0 : docs.size()));
        docs.forEach(
                d -> {
                    var meta = d.getMetadata();
                    var content = meta.getContent();
                    String text = content instanceof io.agentscope.core.message.TextBlock
                            ? ((io.agentscope.core.message.TextBlock) content).getText()
                            : content.toString();
                    String source = (String) meta.getPayloadValue("source");
                    System.out.println("  - " + text + " (source=" + source + ")");
                });

        System.out.println("[全部完成] Dify Knowledge 基础检索演示结束。");
    }
}
