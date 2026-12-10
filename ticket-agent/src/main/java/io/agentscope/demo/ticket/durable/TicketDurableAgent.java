/*
 * AgentScope 快速通关系列 · 第 18 关 Demo
 * 发布版依赖口径：agentscope 2.1.0-SNAPSHOT + agentscope-durable-adapter-harness-agentscope + agentscope-extensions-durable-jdbc 2.1.0-SNAPSHOT（dev/research）
 * 注意：Durable 属于 2.1.0-SNAPSHOT dev/research 能力，非 GA；本 Demo 演示架构前瞻。
 */
package io.agentscope.demo.ticket.durable;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.model.ChatModelBase;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.core.model.ToolSchema;
import io.agentscope.durable.DurableRuntime;
import io.agentscope.durable.DurableTypes.SessionKey;
import io.agentscope.durable.EventStreamOptions;
import io.agentscope.durable.SessionStreamEvent;
import io.agentscope.durable.agentscope.AgentScopeAdapter;
import io.agentscope.extensions.durable.jdbc.LocalBackend;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import reactor.core.publisher.Flux;

/**
 * 第 18 关 Demo：Durable 长任务工作流。
 * 演示：创建 DurableRuntime + 本地 SQLite 后端，提交 Turn、等待结果、跨会话恢复。
 * Durable 属于 2.1.0-SNAPSHOT dev/research，非 GA；生产采用前需在独立环境验证。
 */
public class TicketDurableAgent {

    private static final DurableRuntime RUNTIME;

    static {
        // 模型：离线演示用，实际生产请替换为真实模型
        Model model =
                new ChatModelBase() {
                    @Override
                    public String getModelName() {
                        return "offline-ticket-agent";
                    }

                    @Override
                    protected Flux<ChatResponse> doStream(
                            List<io.agentscope.core.message.Msg> messages,
                            List<ToolSchema> tools,
                            GenerateOptions options) {
                        String last =
                                messages.stream()
                                        .filter(m -> "user".equals(m.getRole().name()))
                                        .map(m ->
                                                m.getContent().stream()
                                                        .map(
                                                                c ->
                                                                        c instanceof
                                                                                    io.agentscope.core.message.TextBlock
                                                                            ? ((io.agentscope.core.message.TextBlock) c)
                                                                                    .getText()
                                                                            : "")
                                                        .reduce("", String::concat))
                                        .reduce("", (a, b) -> a + "\n" + b);
                        String reply =
                                "工单助手已收到：" + last.trim() + "（演示模式，实际请配置真实模型）";
                        return Flux.just(
                                ChatResponse.builder()
                                        .content(
                                                List.of(
                                                        io.agentscope.core.message.TextBlock.builder()
                                                                .text(reply)
                                                                .build()))
                                                                .build());
                    }
                };

        var adapter =
                AgentScopeAdapter.forReAct(
                        binding ->
                                ReActAgent.builder()
                                        .name("ticket-assistant")
                                        .sysPrompt("你是工单助手。请用中文回答，简洁友好。")
                                        .model(model)
                                        .maxIters(10),
                        List.of());

        var backend = LocalBackend.open(Path.of("./durable-demo-data"));
        RUNTIME =
                DurableRuntime.builder()
                        .backend(backend)
                        .harness("ticket-assistant", "v1", adapter)
                        .build();
    }

    public static void main(String[] args) throws Exception {
        var key = new SessionKey("customer-service", "ticket-10086");

        // 会话 1：提交任务
        var session1 = RUNTIME.createSession(key, "ticket-assistant");
        var turn1 = session1.submit("review-1", "帮我查一下订单 10086 的退款状态。");
        RUNTIME.start();
        var outcome1 = turn1.await(Duration.ofSeconds(30)).toCompletableFuture().join();
        System.out.println("[会话 1] Turn ID: " + turn1.turnId());
        System.out.println("[会话 1] 状态：" + outcome1.status());
        System.out.println("[会话 1] 结果：" + outcome1.output());
        session1.close();

        // 会话 2：跨会话恢复——用相同的 SessionKey 查询已有 Turn
        var session2 = RUNTIME.createSession(key, "ticket-assistant");
        var existingTurn = session2.getTurn("review-1");
        System.out.println("[会话 2] 恢复 Turn ID: " + existingTurn.turnId());
        System.out.println("[会话 2] 状态：" + existingTurn.status());
        session2.close();

        // 演示：新的 Turn 在同一 Session 中排队
        var session3 = RUNTIME.createSession(key, "ticket-assistant");
        var followUp = session3.submit("review-2", "请把刚才的退款单导出为 CSV。");
        RUNTIME.start();
        var outcome3 = followUp.await(Duration.ofSeconds(30)).toCompletableFuture().join();
        System.out.println("[会话 3] 新 Turn ID: " + followUp.turnId());
        System.out.println("[会话 3] 状态：" + outcome3.status());
        session3.close();

        RUNTIME.close();
        System.out.println("[全部完成] Durable 长任务工作流演示结束。");
    }
}
