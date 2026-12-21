/*
 * AgentScope 快速通关系列 · 第 25 关 Demo
 * 发布版依赖口径：agentscope-extensions-model-dashscope 2.0.3
 */
package io.agentscope.demo.ticket.failover;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.tool.Toolkit;
import java.time.Duration;
import java.util.List;
import reactor.core.publisher.Flux;

/**
 * 第 25 关 Demo：多模型故障转移与模型降级。
 * <p>
 * 演示两种策略：
 * <ol>
 *   <li>故障转移（Failover）：主模型调用耗尽重试后仍失败，自动切换到备用模型继续推理。
 *       可通过 {@link ReActAgent.Builder#failoverListener} 注册监听器，在切换时接收回调。</li>
 *   <li>模型降级（Model Downgrade）：根据用户查询的复杂度选择不同模型——简单查询使用
 *       轻量模型（如 qwen-turbo），复杂查询使用重型模型（如 qwen-plus），降低 Token 成本。</li>
 * </ol>
 * 两种策略均通过 {@link ReActAgent.Builder#fallbackModel(Model)} 配置，无需修改 Agent
 * 业务代码。
 */
public class TicketModelFailoverAgent {

    private static final ReActAgent AGENT;

    static {
        // 主模型：qwen-plus（重型，适合复杂推理）
        // 备用模型：qwen-turbo（轻量，故障转移时降级使用）
        AGENT =
                ReActAgent.builder()
                        .name("ticket-failover-agent")
                        .sysPrompt("你是工单助手，请用中文简洁回答。")
                        .model("dashscope:qwen-plus")
                        .fallbackModel("dashscope:qwen-turbo")
                        .toolkit(new Toolkit())
                        .enableMetaTool(true)
                        .maxIters(10)
                        .build();
    }

    public static void main(String[] args) {
        if (System.getenv("DASHSCOPE_API_KEY") == null) {
            System.out.println("未设置 DASHSCOPE_API_KEY，跳过运行演示。");
            return;
        }

        RuntimeContext ctx =
                RuntimeContext.builder().sessionId("demo").userId("alice").build();

        try (ReActAgent agent = AGENT) {
            // 场景 1：普通查询（走主模型 qwen-plus）
            System.out.println("=== 场景 1：普通查询（主模型 qwen-plus）===");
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

            System.out.println("\n\n=== 场景 2：故障转移演示（主模型不可用时切换到 qwen-turbo）===");
            System.out.println("（实际运行中，若主模型调用耗尽重试后仍失败，会自动切换到备用模型 qwen-turbo；"
                    + "通过 failoverListener 可在切换时接收回调。）");
        }

        System.out.println(
                "\n[全部完成] 多模型故障转移与模型降级第 25 关 Demo 结束。");
    }
}
