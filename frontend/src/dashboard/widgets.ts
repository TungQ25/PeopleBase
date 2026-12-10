import catalog from "./widgetCatalog.json" with { type: "json" };

type WidgetKind = "summary_card" | "attention_item" | "quick_action";

interface DashboardDestinationBinding {
  permissionCode: string;
  to: `/${string}`;
  label?: string;
}

export interface DashboardWidgetDefinition {
  id: string;
  kind: WidgetKind;
  label: string;
  binding: {
    destinations: Readonly<Record<string, DashboardDestinationBinding>>;
  } | null;
}

interface WidgetContext {
  widgetId: string;
  permissionCode: string;
  destinationId: string;
  resultKey: string;
  scopeKey: string;
  scopeLabel: string;
  detail?: string;
}

// An internal view model for a result already authorized and scoped by the backend.
// Each destination and action must be authorized independently before supplying a result.
export type AuthorizedDashboardResult = WidgetContext & (
  | { kind: "summary_card"; value: number | string }
  | { kind: "attention_item" }
  | { kind: "quick_action" }
);

interface DashboardLink {
  key: string;
  label: string;
  to: string;
  scopeLabel: string;
  detail?: string;
}

const definitions = new Map<string, DashboardWidgetDefinition>(
  (catalog.widgets as DashboardWidgetDefinition[]).map((widget) => [widget.id, widget]),
);

export function selectDashboardWidgets(
  authorizedResults: readonly AuthorizedDashboardResult[],
  widgetDefinitions: ReadonlyMap<string, DashboardWidgetDefinition> = definitions,
) {
  const summary: (DashboardLink & { value: number | string })[] = [];
  const attention: DashboardLink[] = [];
  const actions: DashboardLink[] = [];
  const seen = new Set<string>();

  // Preserve the order of authorized results so assigned work can come first.
  for (const result of authorizedResults) {
    const widget = widgetDefinitions.get(result.widgetId);
    const binding = widget?.binding;
    if (!binding || widget.kind !== result.kind) continue;
    if (!Object.hasOwn(binding.destinations, result.destinationId)) continue;
    const destination = binding.destinations[result.destinationId];
    if (destination.permissionCode !== result.permissionCode) continue;
    if (!result.resultKey.trim() || !result.scopeKey.trim() || !result.scopeLabel.trim()) continue;

    // The adapter supplies the same result key for identical queries/actions across grants.
    const key = JSON.stringify([
      result.kind, result.resultKey, result.scopeKey, destination.to,
    ]);
    if (seen.has(key)) continue;

    const link = {
      key,
      label: destination.label ?? widget.label,
      to: destination.to,
      scopeLabel: result.scopeLabel,
      detail: result.detail,
    };

    switch (result.kind) {
      case "summary_card": {
        const hasValue = typeof result.value === "number"
          ? Number.isFinite(result.value)
          : Boolean(result.value?.trim());
        if (!hasValue || summary.length >= catalog.limits.summary) continue;
        summary.push({ ...link, value: result.value });
        break;
      }
      case "attention_item":
        if (attention.length >= catalog.limits.attention) continue;
        attention.push(link);
        break;
      case "quick_action":
        if (actions.length >= catalog.limits.actions) continue;
        actions.push(link);
        break;
    }
    seen.add(key);
  }

  return { summary, attention, actions };
}
