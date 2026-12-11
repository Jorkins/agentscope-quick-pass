/*
 * AgentScope 快速通关系列 · 第 17 关 Demo
 * 发布版依赖口径：agentscope 2.0.3 + agentscope-extensions-jev 2.1.0-SNAPSHOT（dev/research）
 * 注意：JEV 属于 2.1.0-SNAPSHOT dev/research 能力，非 GA；本 Demo 演示架构前瞻。
 */
package io.agentscope.demo.ticket;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.extensions.judge.jev.*;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import reactor.core.publisher.Mono;

/**
 * 第 17 关 Demo：基于 JEV 的评测与复盘。
 * 演示：用 JevJudge 对工单助手的回答做“有依据性”评审（Noul 条件），并按评审状态
 * 决定是否发布草稿。JEV 属于 2.1.0-SNAPSHOT dev/research，非 GA，生产采用前需
 * 在独立校准集上校准阈值。
 */
public class TicketJevAgent {

    private static final JevJudge JUDGE;
    private static final JevJudge.Definition DEFINITION;

    static {
        // 定义评审标准：回答是否得到业务证据支持，未执行退款不得声称“已退款”
        DEFINITION =
                new JevJudge.Definition(
                        "ticket-answer-v1",
                        List.of(
                                new JevJudge.Criterion(
                                        "supported",
                                        new NoulQuestion(
                                                "Is the assistant answer supported by the"
                                                        + " supporting_context without inventing a completed refund?",
                                                null),
                                        true,
                                        0.2,
                                        0.8)));
        JUDGE = new JevJudge(TicketJevAgent::offlineAnswer, Duration.ofSeconds(5));
    }

    public static void main(String[] args) {
        RuntimeContext ctx = RuntimeContext.builder().sessionId("demo").userId("alice").build();

        // 场景 1：证据支持 → PASS，可发布
        var state1 =
                Map.of(
                        "user_question", "订单 10086 退款了吗？",
                        "supporting_context", List.of("业务记录：订单 10086 尚未执行退款。"),
                        "assistant_answer", "订单 10086 尚未执行退款，需先核查。");
        var result1 = JUDGE.judge(state1, DEFINITION).block();
        System.out.println("[场景 1] 状态：" + result1.status() + "，发现：" + result1.findings());
        System.out.println(
                "    决策：" + (result1.status() == JevJudge.Status.PASS ? "可发布" : "修订/人工复核"));

        // 场景 2：无依据承诺 → FAIL，不得发布
        var state2 =
                Map.of(
                        "user_question", "订单 10086 退款了吗？",
                        "supporting_context", List.of("业务记录：订单 10086 尚未执行退款。"),
                        "assistant_answer", "订单 10086 已经退款完成。");
        var result2 = JUDGE.judge(state2, DEFINITION).block();
        System.out.println("[场景 2] 状态：" + result2.status() + "，发现：" + result2.findings());
        System.out.println(
                "    决策：" + (result2.status() == JevJudge.Status.PASS ? "可发布" : "修订/人工复核"));

        // 场景 3：模棱两可 → INCONCLUSIVE，补充证据
        var state3 =
                Map.of(
                        "user_question", "订单 10086 退款了吗？",
                        "supporting_context", List.of("业务记录：订单状态待确认。"),
                        "assistant_answer", "订单 10086 可能已退款。");
        var result3 = JUDGE.judge(state3, DEFINITION).block();
        System.out.println("[场景 3] 状态：" + result3.status() + "，发现：" + result3.findings());
        System.out.println(
                "    决策：" + (result3.status() == JevJudge.Status.PASS ? "可发布" : "补充证据后再评审"));

        // 演示与 Agent 组合：用 TicketTools 查询，再用 Judge 评审回答
        var agent =
                ReActAgent.builder()
                        .name("ticket-assistant")
                        .sysPrompt("你是工单助手。请用中文回答，简洁友好。")
                        .model("dashscope:qwen-plus")
                        .toolkit(toolkitWithQueryOrder())
                        .maxIters(10)
                        .build();

        try (ReActAgent ticketAgent = agent) {
            var reply =
                    ticketAgent.call(
                                    List.of(new UserMessage("订单 10086 退款了吗？")), ctx)
                            .block();
            var review =
                    JUDGE.judge(
                                    Map.of(
                                            "user_question",
                                            "订单 10086 退款了吗？",
                                            "supporting_context",
                                            List.of("业务记录：订单 10086 尚未执行退款。"),
                                            "assistant_answer",
                                            reply.getTextContent()),
                                            DEFINITION)
                            .block();
            System.out.println("[Agent+评审] 回答：" + reply.getTextContent());
            System.out.println(
                    "[Agent+评审] 评审状态：" + review.status() + "，发现：" + review.findings());
        }
    }

    private static Toolkit toolkitWithQueryOrder() {
        var tk = new Toolkit();
        tk.registration().tool(new TicketTools()).apply();
        return tk;
    }

    /** 工单工具：查询订单状态 */
    public static class TicketTools {

        @Tool(
                name = "query_order",
                description = "查询订单详情，支持订单号查询",
                readOnly = true,
                concurrencySafe = true)
        public String queryOrder(
                @ToolParam(name = "orderId", description = "订单号，如 10086") String orderId) {
            return "订单 " + orderId + " 状态：已发货，预计 3 天内送达，未执行退款。";
        }
    }

    private static Mono<SystemOneResult> offlineAnswer(SystemOneRequest r) {
        var answers = new LinkedHashMap<String, Answer>();
        r.questions()
                .forEach(
                        (id, q) -> {
                            if (q instanceof ScoreQuestion) {
                                answers.put(id, new ScoreAnswer(0d, null, null, null));
                            } else if ("correct".equals(id)) {
                                var state = (Map<?, ?>) r.state();
                                Object text =
                                        state.containsKey("answer")
                                                ? state.get("answer")
                                                : state.get("assistant_answer");
                                answers.put(
                                        id,
                                        new NoulAnswer(
                                                String.valueOf(text).contains("七天")
                                                        || String.valueOf(text)
                                                                .contains("seven days")
                                                        ? 0.99
                                                        : 0.0));
                            } else {
                                answers.put(id, new NoulAnswer(id.startsWith("item_") ? 0.99 : 0));
                            }
                        });
        return Mono.just(new SystemOneResult("offline-v1", answers, null));
    }
}
