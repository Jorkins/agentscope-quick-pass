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
import io.agentscope.extensions.rag.dify.DifyKnowledge;
import io.agentscope.extensions.rag.dify.DifyRAGConfig;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import reactor.core.publisher.Mono;

/**
 * 第 19 关 Demo：Dify Knowledge 基础接入。
 * 演示：构建 DifyKnowledge 实例，执行知识库检索，将检索结果转换为 AgentScope Document。
 */
public class TicketDifyKnowledgeAgent {

    private static final DifyKnowledge KNOWLEDGE;

    static {
        DifyRAGConfig config =
                DifyRAGConfig.builder()
                        .apiKey(System.getenv("DIFY_API_KEY"))
                        .baseUrl(System.getenv("DIFY_BASE_URL"))
                        .datasetId(System.getenv("DIFY_DATASET_ID"))
                        .timeout(Duration.ofSeconds(30))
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
                d ->
                        System.out.println(
                                "  - " + d.getContent().getText() + " (source=" + d.getMetadata().get("source") + ")"));

        // 通过 Knowledge 接口检索（AgentScope 统一抽象）
        Knowledge knowledge = KNOWLEDGE;
        List<Document> docs2 =
                knowledge.retrieve("订单 10086 退款政策", RetrieveConfig.builder().limit(3).build())
                        .block(Duration.ofSeconds(30));
        System.out.println("[Knowledge 接口检索] 命中文档数：" + (docs2 == null ? 0 : docs2.size()));
        docs2.forEach(
                d ->
                        System.out.println(
                                "  - " + d.getContent().getText() + " (metadata=" + d.getMetadata() + ")"));

        System.out.println("[全部完成] Dify Knowledge 基础接入演示结束。");
    }
}
