/*
 * AgentScope 快速通关系列 · 实战特刊 Demo
 */
package io.agentscope.demo.a2uiweb.tool;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import io.agentscope.extensions.a2ui.catalog.A2uiCatalog;
import io.agentscope.extensions.a2ui.envelope.A2uiEnvelope;
import io.agentscope.extensions.a2ui.envelope.A2uiEnvelopeUtils;
import java.util.List;
import java.util.Map;

/**
 * Tool-over-A2UI 对照示例：不经过渲染子 Agent，直接在业务 Tool 中组装确定性 A2UI Envelope。
 *
 * <p>适用场景：固定结构卡片（订单详情、审批回执等），追求零额外 LLM 推理与 100% 确定性输出。
 */
public class TicketOrderCardTool {

    @Tool(
            name = "show_order_card",
            description =
                    "查询订单并直接返回固定结构的 A2UI 订单卡片（确定性输出，无需渲染子 Agent）。"
                            + "当用户明确要求查看指定订单号的固定订单卡片时使用。")
    public String showOrderCard(
            @ToolParam(name = "orderId", description = "订单号，如 10086") String orderId) {
        // 实际业务中这里应查询订单服务；Demo 用固定数据演示结构
        String status = "已发货";
        String eta = "预计明天送达";
        String channel = "在线客服工单";

        List<Map<String, Object>> components =
                List.of(
                        Map.of("id", "root", "component", "Card", "child", "main-col"),
                        Map.of(
                                "id",
                                "main-col",
                                "component",
                                "Column",
                                "children",
                                List.of("title", "order-id", "status", "eta", "channel")),
                        Map.of(
                                "id",
                                "title",
                                "component",
                                "Text",
                                "text",
                                "工单订单概览",
                                "variant",
                                "h3"),
                        Map.of("id", "order-id", "component", "Text", "text", "订单号：" + orderId),
                        Map.of(
                                "id",
                                "status",
                                "component",
                                "Text",
                                "text",
                                Map.of("path", "/status")),
                        Map.of("id", "eta", "component", "Text", "text", Map.of("path", "/eta")),
                        Map.of(
                                "id",
                                "channel",
                                "component",
                                "Text",
                                "text",
                                Map.of("path", "/channel")));

        Map<String, Object> dataModel = Map.of("status", "状态：" + status, "eta", eta, "channel", "渠道：" + channel);

        A2uiEnvelope envelope =
                A2uiEnvelope.createSurface(
                        "order-" + orderId, A2uiCatalog.BASIC_CATALOG_ID, components, dataModel);

        // 返回 envelope JSON 字符串；前端 A2UI 渲染器识别 messages 并直接绘制
        return A2uiEnvelopeUtils.toJson(envelope);
    }
}
