/*
 * AgentScope 快速通关系列 · 第 22 关 Demo
 * 发布版依赖口径：agentscope-extensions-rag-dify 2.1.0-SNAPSHOT（dev/research）
 * 注意：Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
package io.agentscope.demo.ticket.middleware;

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
import io.agentscope.core.rag.model.RetrieveConfig;
import io.agentscope.core.rag.integration.dify.DifyKnowledge;
import io.agentscope.core.rag.integration.dify.DifyRAGConfig;
import io.agentscope.core.tool.Toolkit;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import reactor.core.publisher.Flux;

/**
 * 第 22 关 Demo：中间件与 RAG 集成。
 * <p>
 * 演示两个中间件协同工作：
 * <ol>
 *   <li>{@link RagInjectionMiddleware}：在 {@code onAgent} 阶段，基于用户最新消息检索 Dify
 *       知识库，将检索结果构造为 {@link SystemMessage} 注入到输入消息列表最前面，作为
 *       RAG 上下文供 Agent 推理使用。</li>
 *   <li>{@link ContentFilterMiddleware}：在 {@code onAgent} 阶段，拦截事件流，对
 *       {@link TextBlockDeltaEvent} 做敏感信息脱敏（手机号、订单号），实现输出侧内容
 *       过滤。</li>
 * </ol>
 * 中间件通过 {@link ReActAgent.Builder#middleware(MiddlewareBase)} 注册，{@code order()}
 * 值越大越靠外（先进入、后退出）。
 * <p>
 * Dify RAG 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
public class TicketMiddlewareRagAgent {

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

        // 注册中间件：RAG 注入（外层，order=10，先处理输入）+ 内容脱敏（内层，order=5，
        // 最后处理输出）
        AGENT =
                ReActAgent.builder()
                        .name("ticket-middleware-rag-agent")
                        .sysPrompt("你是工单助手，基于知识库上下文回答用户问题。")
                        .model("dashscope:qwen-plus")
                        .toolkit(TOOLKIT)
                        .middleware(new RagInjectionMiddleware(KNOWLEDGE))
                        .middleware(new ContentFilterMiddleware())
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
                                            "订单 10086 的退款政策是什么？联系电话 13800138000")),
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
                "\n[全部完成] 中间件与 RAG 集成第 22 关 Demo 结束。");
    }

    /**
     * RAG 注入中间件：在 {@code onAgent} 阶段检索知识库，将检索结果作为
     * {@link SystemMessage} 注入到输入消息列表最前面。
     */
    public static class RagInjectionMiddleware implements MiddlewareBase {

        private final Knowledge knowledge;

        public RagInjectionMiddleware(Knowledge knowledge) {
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

            String ragContext;
            if (lastUserQuery != null && !lastUserQuery.isBlank()) {
                try {
                    List<Document> docs =
                            knowledge
                                    .retrieve(
                                            lastUserQuery,
                                            RetrieveConfig.builder()
                                                    .limit(3)
                                                    .scoreThreshold(0.5)
                                                    .build())
                                    .block(Duration.ofSeconds(30));
                    ragContext = formatRagContext(docs);
                } catch (Exception e) {
                    ragContext = "[知识库检索失败：" + e.getMessage() + "]";
                }
            } else {
                ragContext = "";
            }

            if (ragContext != null && !ragContext.isBlank()) {
                List<Msg> newMsgs = new ArrayList<>();
                newMsgs.add(new SystemMessage("【知识库上下文】\n" + ragContext));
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

        private String formatRagContext(List<Document> docs) {
            if (docs == null || docs.isEmpty()) {
                return "知识库中未检索到相关文档。";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < docs.size(); i++) {
                Document d = docs.get(i);
                var meta = d.getMetadata();
                sb.append(
                        String.format(
                                "[文档%d] %s (得分: %s)\n",
                                i + 1,
                                meta.getContentText(),
                                d.getScore() == null ? "N/A" : String.format("%.3f", d.getScore())));
            }
            return sb.toString();
        }
    }

    /**
     * 内容脱敏中间件：在 {@code onAgent} 阶段拦截事件流，对
     * {@link TextBlockDeltaEvent} 做敏感信息脱敏。
     */
    public static class ContentFilterMiddleware implements MiddlewareBase {

        private static final Pattern PHONE = Pattern.compile("1[3-9]\\d{9}");
        private static final Pattern ORDER = Pattern.compile("订单\\s*\\d{4,}");

        @Override
        public int order() {
            return 5;
        }

        @Override
        public Flux<AgentEvent> onAgent(
                Agent agent,
                RuntimeContext ctx,
                AgentInput input,
                Function<AgentInput, Flux<AgentEvent>> next) {

            return next.apply(input).map(event -> {
                if (event instanceof TextBlockDeltaEvent delta) {
                    String text = PHONE.matcher(delta.getDelta()).replaceAll("****");
                    text = ORDER.matcher(text).replaceAll("订单****");
                    return new TextBlockDeltaEvent(
                            delta.getReplyId(), delta.getBlockId(), text);
                }
                return event;
            });
        }
    }
}
