/*
 * AgentScope 快速通关系列 · 第 31 关 Demo
 * 发布版依赖口径：agentscope-extensions-a2ui 2.1.0-SNAPSHOT（dev/research）
 * 注意：A2UI 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
package io.agentscope.demo.ticket.a2ui;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.middleware.AgentInput;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.model.Model;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.extensions.a2ui.A2uiConfig;
import io.agentscope.extensions.a2ui.A2uiMiddleware;
import java.util.List;
import java.util.function.Function;
import reactor.core.publisher.Flux;

/**
 * 第 31 关 Demo：A2UI 中间件扩展。
 * <p>
 * 演示 A2UI（Agent-to-User Interface）结构化界面能力：
 * <ol>
 *   <li>通过 {@link A2uiMiddleware} 将结构化 UI 能力以中间件形式接入 Agent；
 *       中间件自动注册 {@code a2ui_render}（自然语言意图渲染）和
 *       {@code ask_user_question}（结构化问题询问）两个工具。</li>
 *   <li>通过 {@link A2uiConfig} 配置目录资源、最大组件数、渲染超时、问答模式
 *       等参数。</li>
 *   <li>Agent 仅需在自然语言中描述想要的界面（description），由专用的渲染子
 *       Agent 生成组件树，返回 A2UI  envelope JSON；无需手写组件或 props。</li>
 * </ol>
 * 中间件通过 {@link ReActAgent.Builder#middleware(MiddlewareBase)} 注册。
 * <p>
 * A2UI 为 dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
public class TicketA2UIAgent {

    private static final ReActAgent AGENT;

    static {
        // A2UI 配置：使用默认目录，限制每个表面最多 20 个组件，渲染超时 60 秒，
        // 问答使用 A2UI 表单模式，渲染成功后直接作为最终回答（returnDirect）
        A2uiConfig config = A2uiConfig.builder()
                .maxComponents(20)
                .renderTimeout(java.time.Duration.ofSeconds(60))
                .askUserQuestionA2ui(true)
                .returnDirect(true)
                .build();

        // 创建 A2UI 中间件并注册到 Agent
        A2uiMiddleware a2uiMiddleware = new A2uiMiddleware(config);

        AGENT =
                ReActAgent.builder()
                        .name("ticket-a2ui-agent")
                        .sysPrompt("你是工单助手，擅长用结构化界面展示信息。")
                        .model("dashscope:qwen-plus")
                        .toolkit(new Toolkit())
                        .middleware(a2uiMiddleware)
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
            // 场景 1：渲染退款政策结构化界面
            System.out.println("=== 场景 1：渲染退款政策 A2UI 界面 ===");
            agent.streamEvents(
                            List.of(
                                    new UserMessage(
                                            "请以结构化界面展示订单 10086 的退款政策，包括退款期限、退款方式、审批流程。")),
                            ctx)
                    .doOnNext(
                            event -> {
                                if (event.getType() == AgentEventType.TEXT_BLOCK_DELTA) {
                                    System.out.print(
                                            ((TextBlockDeltaEvent) event).getDelta());
                                }
                            })
                    .blockLast();
        }

        System.out.println("\n[全部完成] A2UI 中间件扩展第 31 关 Demo 结束。");
    }

    /**
     * A2UI 工具参数说明（供文档参考，不直接调用）：
     * <ul>
     *   <li>{@code a2ui_render}：{@code description}（必填，自然语言 UI 规范），
     *       {@code context}（可选，需展示的数据），{@code force}（可选，是否强制重新渲染）</li>
     *   <li>{@code ask_user_question}：{@code questions}（必填，问题数组，每项含
     *       {@code id}/{@code question}/{@code type}/{@code options}/{@code placeholder}/{@code required}），
     *       {@code title}/{@code description}/{@code submitText}/{@code mode}（可选）</li>
     * </ul>
     */
    public static class ToolParamDoc {
        // 仅用于文档说明，不实例化
    }
}
