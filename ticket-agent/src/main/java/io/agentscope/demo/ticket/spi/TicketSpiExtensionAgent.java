/*
 * AgentScope 快速通关系列 · 第 29 关 Demo
 * 发布版依赖口径：agentscope-extensions-model-dashscope 2.0.3
 */
package io.agentscope.demo.ticket.spi;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.middleware.AgentInput;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.core.model.ModelCreationContext;
import io.agentscope.core.model.ModelRegistry;
import io.agentscope.core.model.spi.ModelProvider;
import io.agentscope.core.model.ToolSchema;
import io.agentscope.core.tool.Toolkit;
import java.util.List;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import reactor.core.publisher.Flux;

/**
 * 第 29 关 Demo：自定义扩展开发（SPI 机制）。
 * <p>
 * 演示如何基于 AgentScope SPI 机制开发自定义模型提供商：
 * <ol>
 *   <li>实现 {@link ModelProvider} 接口（providerId/supports/create），作为自定义模型
 *       提供商。</li>
 *   <li>通过 {@code META-INF/services/io.agentscope.core.model.spi.ModelProvider} 注册 SPI，
 *       使 {@link ModelRegistry#resolve(String)} 能够自动发现并加载。</li>
 *   <li>通过 {@link ModelRegistry#registerFactory(String, ModelFactory)} 程序化注册
 *       工厂，优先于 SPI 提供商。</li>
 *   <li>通过 {@link ModelRegistry#register(String, Model)} 注册整个模型实例，优先级
 *       最高。</li>
 * </ol>
 * 三种注册方式优先级：实例注册 > 工厂注册 > SPI 提供商。
 */
public class TicketSpiExtensionAgent {

    private static final ReActAgent AGENT;

    static {
        // 程序化注册自定义模型工厂（优先于 SPI 提供商）
        ModelRegistry.registerFactory(
                "custom:mock.*",
                modelId -> new TicketMockModel(modelId));

        // 注册整个模型实例（优先级最高）
        ModelRegistry.register(
                "custom:instance",
                new TicketMockModel("custom:instance"));

        AGENT =
                ReActAgent.builder()
                        .name("ticket-spi-agent")
                        .sysPrompt("你是工单助手，请用中文简洁回答。")
                        .model("custom:mock:qwen-lite")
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
            // 使用通过 SPI/工厂注册的自定义模型进行推理
            System.out.println("=== 使用自定义模型 custom:mock:qwen-lite 进行推理 ===");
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
        }

        // 演示 SPI 自动发现
        System.out.println("\n\n=== SPI 提供商自动发现 ===");
        ServiceLoader<ModelProvider> loader = ServiceLoader.load(ModelProvider.class);
        loader.forEach(
                provider ->
                        System.out.println(
                                "发现 SPI 提供商：providerId=" + provider.providerId()));

        // 演示通过 ModelRegistry.resolve 解析自定义模型
        Model customModel = ModelRegistry.resolve("custom:instance");
        System.out.println(
                "通过 ModelRegistry.resolve('custom:instance') 解析到模型："
                        + customModel.getModelName());

        System.out.println(
                "\n[全部完成] 自定义扩展开发第 29 关 Demo 结束。");
    }

    /**
     * 自定义模型实现：模拟一个轻量级模型，用于演示 SPI 扩展机制。
     * 实际生产中应替换为真实的模型 API 调用。
     */
    public static class TicketMockModel implements Model {

        private final String modelName;

        public TicketMockModel(String modelId) {
            // 从 modelId 中提取裸模型名称（去掉 providerId 前缀）
            String name = modelId;
            if (name.contains(":")) {
                name = name.substring(name.indexOf(':') + 1);
            }
            this.modelName = name;
        }

        @Override
        public Flux<ChatResponse> stream(
                List<Msg> messages, List<ToolSchema> tools, GenerateOptions options) {
            String lastUserText = extractLastUserText(messages);
            String reply = "【自定义模型 " + modelName + "】收到查询：" + lastUserText;
            ChatResponse response =
                    new ChatResponse(
                            null,
                            List.of(TextBlock.builder().text(reply).build()),
                            null,
                            null,
                            null);
            return Flux.just(response);
        }

        @Override
        public String getModelName() {
            return modelName;
        }

        private String extractLastUserText(List<Msg> msgs) {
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
            return "";
        }
    }

    /**
     * 自定义模型提供商：实现 {@link ModelProvider} SPI 接口，通过
     * {@code META-INF/services/io.agentscope.core.model.spi.ModelProvider} 自动发现。
     */
    public static class TicketModelProvider implements ModelProvider {

        private static final String PREFIX = "custom:";

        @Override
        public String providerId() {
            return "custom";
        }

        @Override
        public boolean supports(String modelId) {
            return modelId != null && modelId.startsWith(PREFIX);
        }

        @Override
        public Model create(String modelId) {
            return create(modelId, ModelCreationContext.empty());
        }

        @Override
        public Model create(String modelId, ModelCreationContext context) {
            if (!supports(modelId)) {
                throw new IllegalArgumentException(
                        "Unsupported custom model id: " + modelId);
            }
            return new TicketMockModel(modelId);
        }
    }
}
