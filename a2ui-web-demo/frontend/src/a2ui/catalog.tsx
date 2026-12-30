import { createCatalog, type CatalogDefinitions } from "@copilotkit/a2ui-renderer";
import { z } from "zod3";

/**
 * 前端 Catalog（与后端 A2UI catalog 对齐）。
 * - includeBasicCatalog: true 合并 A2UI Basic 组件（Text/Card/Row/Column/Button/List 等）
 * - 额外注册 TicketStatusBadge 作为自定义业务组件示例
 *
 * catalogId 使用 A2UI v1.0 Basic Catalog 的官方 ID，便于与后端默认 catalog 对齐。
 */
export const TICKET_CATALOG_ID =
  "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json";

export const ticketDefinitions = {
  TicketStatusBadge: {
    description: "工单状态徽标。用于紧凑展示订单/工单状态。",
    props: z.object({
      label: z.string().describe("状态文案，如 已发货/处理中"),
      tone: z
        .enum(["info", "success", "warn", "danger"])
        .optional()
        .describe("语气颜色"),
    }),
  },
} satisfies CatalogDefinitions;

const TONE: Record<string, { bg: string; color: string; border: string }> = {
  info: { bg: "#eff6ff", color: "#1d4ed8", border: "#bfdbfe" },
  success: { bg: "#ecfdf5", color: "#047857", border: "#a7f3d0" },
  warn: { bg: "#fffbeb", color: "#b45309", border: "#fde68a" },
  danger: { bg: "#fef2f2", color: "#b91c1c", border: "#fecaca" },
};

export const ticketCatalog = createCatalog(
  ticketDefinitions,
  {
    TicketStatusBadge: ({ props }) => {
      const tone = TONE[props.tone ?? "info"];
      return (
        <span
          style={{
            display: "inline-block",
            padding: "2px 10px",
            borderRadius: 999,
            fontSize: 12,
            fontWeight: 600,
            background: tone.bg,
            color: tone.color,
            border: `1px solid ${tone.border}`,
          }}
        >
          {props.label}
        </span>
      );
    },
  },
  { catalogId: TICKET_CATALOG_ID, includeBasicCatalog: true },
);

export const ticketA2uiTheme = {
  primaryColor: "#0f62fe",
  agentDisplayName: "TicketAgent",
};
