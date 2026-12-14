/*
 * AgentScope 快速通关系列 · 第 19 关 Demo
 * 发布版依赖口径：agentscope 2.0.3 + agentscope-extensions-model-* 2.1.0-SNAPSHOT（dev/research）
 * 注意：模型扩展为 2.1.0-SNAPSHOT dev/research 能力，非 GA；生产采用前需单独评估风险。
 */
package io.agentscope.demo.ticket.model;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.model.ModelRegistry;
import io.agentscope.extensions.model.dashscope.DashScopeChatModel;
import io.agentscope.extensions.model.dashscope.formatter.DashScopeChatFormatter;
import io.agentscope.extensions.model.ollama.OllamaChatModel;
import io.agentscope.extensions.model.ollama.formatter.OllamaChatFormatter;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;

/**
 * 第 19 关 Demo：模型扩展生态 - 多模型提供商接入。
 * 演示：1) 字符串 model id，由 ModelRegistry 自动解析；
 * 2) 显式 Model builder，自定义 API Key、base URL、生成参数；
 * 3) 不同模型提供商（DashScope / Ollama）切换。
 */
public class TicketModelRouterV2Agent {

    // 方式 A：字符串 model id，由 ModelRegistry 自动解析（最轻量）
    private static final ReActAgent STRING_ID_AGENT =
            ReActAgent.builder()
                    .name("ticket-assistant-string-id")
                    .sysPrompt("你是工单助手。请用中文回答，简洁友好。")
                    .model("dashscope:qwen-plus")
                    .maxIters(10)
                    .build();

    // 方式 B：显式 Model builder，自定义 API Key、base URL、超时、生成参数
    private static final DashScopeChatModel DASHSCOPE_MODEL =
            DashScopeChatModel.builder()
                    .apiKey(System.getenv("DASHSCOPE_API_KEY"))
                    .modelName("qwen-plus")
                    .stream(true)
                    .formatter(new DashScopeChatFormatter())
                    .build();

    private static final ReActAgent DASHSCOPE_AGENT =
            ReActAgent.builder()
                    .name("ticket-assistant-dashscope")
                    .sysPrompt("你是工单助手。请用中文回答，简洁友好。")
                    .model(DASHSCOPE_MODEL)
                    .maxIters(10)
                    .build();

    // 方式 C：Ollama 本地模型（需要本地 Ollama 服务）
    private static final OllamaChatModel OLLAMA_MODEL =
            OllamaChatModel.builder()
                    .modelName("qwen2.5:7b")
                    .baseUrl("http://localhost:11434")
                    .stream(true)
                    .formatter(new OllamaChatFormatter())
                    .build();

    private static final ReActAgent OLLAMA_AGENT =
            ReActAgent.builder()
                    .name("ticket-assistant-ollama")
                    .sysPrompt("你是工单助手。请用中文回答，简洁友好。")
                    .model(OLLAMA_MODEL)
                    .maxIters(10)
                    .build();

    public static void main(String[] args) {
        RuntimeContext ctx = RuntimeContext.builder().sessionId("demo").userId("alice").build();

        // 启动时检查模型提供商可用性（不实际创建模型）
        boolean dashscopeAvailable = ModelRegistry.canResolve("dashscope:qwen-plus");
        System.out.println("[检查] dashscope:qwen-plus 可解析=" + dashscopeAvailable);

        if (!dashscopeAvailable) {
            System.out.println("未检测到 DashScope 扩展模块或 DASHSCOPE_API_KEY，跳过运行。");
            return;
        }

        try (ReActAgent agent = STRING_ID_AGENT) {
            Msg reply =
                    agent.call(
                                    List.of(new UserMessage("你好，订单 10086 的物流到哪了？")), ctx)
                            .block();
            System.out.println("[方式 1 - 字符串 model id] " + reply.getTextContent());
        }

        try (ReActAgent agent = DASHSCOPE_AGENT) {
            agent.streamEvents(
                            List.of(new UserMessage("帮我催一下订单 10086")), ctx)
                    .doOnNext(event -> {
                        switch (event.getType()) {
                            case TEXT_BLOCK_DELTA -> System.out.print(
                                    ((TextBlockDeltaEvent) event).getDelta());
                            case TOOL_CALL_START -> System.out.println(
                                    "\n[tool] " + ((ToolCallStartEvent) event).getToolCallName());
                            default -> {
                            }
                        }
                    })
                    .blockLast();
            System.out.println("\n[方式 2 - 显式 Model builder] 流式响应完成。");
        }

        // Ollama 可选：如果本地有 Ollama 服务
        if (System.getenv("OLLAMA_BASE_URL") != null) {
            try (ReActAgent agent = OLLAMA_AGENT) {
                agent.streamEvents(
                                List.of(new UserMessage("你好，我是工单助手。")), ctx)
                        .doOnNext(event -> {
                            if (event.getType() == AgentEventType.TEXT_BLOCK_DELTA) {
                                System.out.print(
                                        ((TextBlockDeltaEvent) event).getDelta());
                            }
                        })
                        .blockLast();
                System.out.println("\n[方式 3 - Ollama 本地模型] 流式响应完成。");
            }
        } else {
            System.out.println("[方式 3 - Ollama] 未设置 OLLAMA_BASE_URL，跳过演示。");
        }

        System.out.println("[全部完成] 模型扩展演示结束。");
    }
}
