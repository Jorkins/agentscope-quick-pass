/*
 * AgentScope 快速通关系列 · 实战特刊 Demo
 */
package io.agentscope.demo.a2uiweb.config;

import io.agentscope.core.agui.adapter.strategy.AguiEventEnricher;
import io.agentscope.core.agui.adapter.strategy.AguiStreamContext;
import io.agentscope.core.agui.event.AguiEvent;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.util.JsonUtils;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 把 A2UI 工具返回的 envelope（出现在 TOOL_CALL_RESULT.content 中）额外转换为
 * ACTIVITY_SNAPSHOT(a2ui-surface)，这样 CopilotKit 的 A2UI renderer 可以直接渲染。
 *
 * <p>为什么需要它：A2uiMiddleware 通过工具结果返回 envelope JSON；AG-UI 默认会把它作为
 * TOOL_CALL_RESULT 文本发给前端，但 CopilotKit 的 A2UI 渲染通道消费的是
 * ACTIVITY_SNAPSHOT(type=a2ui-surface, content.a2ui_operations=[...])。
 */
@Component
public class A2uiActivityEnricher implements AguiEventEnricher {

    public static final String ACTIVITY_A2UI_SURFACE = "a2ui-surface";

    @Override
    public List<AguiEvent> enrich(
            AgentEvent source, List<AguiEvent> events, AguiStreamContext context) {
        if (events == null || events.isEmpty()) {
            return events;
        }
        List<AguiEvent> out = new ArrayList<>(events.size() + 2);
        for (AguiEvent event : events) {
            out.add(event);
            if (event instanceof AguiEvent.ToolCallResult result) {
                AguiEvent activity = toActivity(result, context);
                if (activity != null) {
                    out.add(activity);
                }
            }
        }
        return out;
    }

    private AguiEvent toActivity(AguiEvent.ToolCallResult result, AguiStreamContext context) {
        String text = result.content();
        if (text == null || !text.contains("\"messages\"") || !text.contains("\"version\"")) {
            return null;
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> envelope = JsonUtils.getJsonCodec().fromJson(text, Map.class);
            Object messagesObj = envelope.get("messages");
            if (!(messagesObj instanceof List<?> messages) || messages.isEmpty()) {
                return null;
            }
            String surfaceId = extractSurfaceId(messages);

            Map<String, Object> content = new LinkedHashMap<>();
            content.put("a2ui_operations", messages); // CopilotKit A2UI renderer 读取该字段
            content.put("surfaceId", surfaceId);
            content.put("source", "a2ui-middleware");

            return new AguiEvent.ActivitySnapshot(
                    context.getThreadId(),
                    context.getRunId(),
                    "a2ui-" + surfaceId,
                    ACTIVITY_A2UI_SURFACE,
                    content);
        } catch (Exception ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static String extractSurfaceId(List<?> messages) {
        for (Object m : messages) {
            if (!(m instanceof Map<?, ?> msg)) {
                continue;
            }
            for (Object op : msg.values()) {
                if (op instanceof Map<?, ?> opMap && opMap.get("surfaceId") != null) {
                    return String.valueOf(opMap.get("surfaceId"));
                }
            }
        }
        return "surface-" + System.currentTimeMillis();
    }
}
