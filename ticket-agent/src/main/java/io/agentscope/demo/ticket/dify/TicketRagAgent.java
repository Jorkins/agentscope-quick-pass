/*
 * AgentScope 快速通关系列 · 第 21 关 Demo
 * 发布版依赖口径：agentscope-extensions-rag-dify 2.1.0-SNAPSHOT（dev/research）
 * 注意：Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
package io.agentscope.demo.ticket.dify;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.rag.Knowledge;
import io.agentscope.core.rag.model.Document;
import io.agentscope.core.rag.model.DocumentMetadata;
import io.agentscope.core.rag.model.RetrieveConfig;
import io.agentscope.core.rag.integration.dify.DifyKnowledge;
import io.agentscope.core.rag.integration.dify.DifyRAGConfig;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import io.agentscope.core.tool.Toolkit;
import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;
import reactor.core.publisher.Mono;

/**
 * 第 21 关 Demo：RAG 与 Agent 深度集成（Agentic RAG）。
 * <p>
 * 知识检索不再由调用侧主动拉取，而是交给 Agent 自主决定：Agent 将
 * {@link Knowledge#retrieve(String, RetrieveConfig)} 包装成一个 {@link Tool}，注册到
 * {@link Toolkit}，由 ReActAgent 在推理过程中自主判断是否调用知识库检索。
 * <p>
 * 演示：1) 将 Dify 知识库检索能力封装为 Agent 工具；2) ReActAgent 自主触发检索并
 * 基于检索结果回答；3) 检索结果中的文档元数据（分值、来源）随回答一并呈现。
 * Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
public class TicketRagAgent {

    private static final DifyKnowledge KNOWLEDGE;
    private static final Toolkit TOOLKIT = new Toolkit();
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

        // 把知识库检索能力包装成 Agent 工具，注册到工具箱
        TOOLKIT.registration().tool(new RagTools(KNOWLEDGE)).apply();

        AGENT =
                ReActAgent.builder()
                        .name("ticket-rag-assistant")
                        .sysPrompt(
                                "你是工单知识库助手。用户提问时，如有相关知识库文档，"
                                        + "请先调用 retrieve_knowledge 工具检索，再基于检索结果"
                                        + "用中文简洁作答；若检索无相关结果，则据已有知识回答并"
                                        + "说明未在知识库中找到依据。")
                        .model("dashscope:qwen-plus")
                        .toolkit(TOOLKIT)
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
                            List.of(new UserMessage("订单 10086 的退款政策是什么？")),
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

        System.out.println("\n[全部完成] RAG 与 Agent 深度集成第 21 关 Demo 结束。");
    }

    /** 知识库检索工具：封装 Knowledge.retrieve()，供 Agent 自主调用。 */
    public static class RagTools {

        private final Knowledge knowledge;

        public RagTools(Knowledge knowledge) {
            this.knowledge = knowledge;
        }

        @Tool(
                name = "retrieve_knowledge",
                description =
                        "从知识库检索与查询相关的文档。当用户询问退款、物流、发票等"
                                + "工单业务知识时优先调用。",
                readOnly = true,
                concurrencySafe = true)
        public String retrieveKnowledge(
                @ToolParam(
                                name = "query",
                                description = "用于检索知识库的查询关键词，如 订单退款政策")
                        String query) {
            List<Document> docs;
            try {
                docs =
                        knowledge
                                .retrieve(
                                        query,
                                        RetrieveConfig.builder()
                                                .limit(5)
                                                .scoreThreshold(0.5)
                                                .build())
                                .block(Duration.ofSeconds(30));
            } catch (Exception e) {
                return "知识库检索失败：" + e.getMessage();
            }
            if (docs == null || docs.isEmpty()) {
                return "知识库中未检索到与 \"" + query + "\" 相关的文档。";
            }
            return docs.stream()
                    .map(this::formatDocument)
                    .collect(Collectors.joining("\n\n"));
        }

        private String formatDocument(Document doc) {
            DocumentMetadata meta = doc.getMetadata();
            String text = meta.getContentText();
            String source = String.valueOf(meta.getPayloadValue("source"));
            Double score = doc.getScore();
            return String.format(
                    "- %s\n  来源：%s；文档ID：%s；分片：%s；相关性得分：%s",
                    text,
                    source,
                    meta.getDocId(),
                    meta.getChunkId(),
                    score == null ? "未评分" : String.format("%.3f", score));
        }
    }
}
