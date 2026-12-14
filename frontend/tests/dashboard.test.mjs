import assert from "node:assert/strict";
import { test } from "node:test";
import catalog from "../src/dashboard/widgetCatalog.json" with { type: "json" };
import { selectDashboardWidgets } from "../src/dashboard/widgets.ts";

const binding = {
  destinations: {
    directory: { permissionCode: "fixture.directory", to: "/employees" },
    accounts: { permissionCode: "fixture.accounts", to: "/accounts", label: "Accounts queue" },
  },
};

function definition(id, kind = "summary_card") {
  return { id, kind, label: "Test widget", binding };
}

function result(widget, overrides = {}) {
  return {
    widgetId: widget.id,
    kind: widget.kind,
    permissionCode: binding.destinations.directory.permissionCode,
    destinationId: "directory",
    resultKey: widget.id,
    scopeKey: "team:2",
    scopeLabel: "Team A",
    value: 0,
    ...overrides,
  };
}

function definitions(...widgets) {
  return new Map(widgets.map((widget) => [widget.id, widget]));
}

test("all 105 production widgets stay hidden while their bindings are on hold", () => {
  assert.equal(catalog.widgets.length, 105);
  assert.equal(new Set(catalog.widgets.map(({ id }) => id)).size, 105);
  assert.ok(catalog.widgets.every(({ binding }) => binding === null));
  const candidates = catalog.widgets.map((widget) => result(widget));
  assert.deepEqual(selectDashboardWidgets(candidates), { summary: [], attention: [], actions: [] });
});

test("a missing widget, mismatched permission, scope or destination cannot enable an item", () => {
  const widget = definition("fixture.card");
  const candidates = [
    result(widget, { widgetId: "fixture.unknown" }),
    result(widget, { kind: "quick_action" }),
    result(widget, { permissionCode: "other" }),
    result(widget, { scopeKey: "" }),
    result(widget, { scopeLabel: "" }),
    result(widget, { destinationId: "unavailable" }),
    result(widget, { destinationId: "constructor" }),
  ];
  assert.deepEqual(selectDashboardWidgets(candidates, definitions(widget)).summary, []);
});

test("duplicate results collapse across grants and different scopes retain their own values", () => {
  const team = definition("fixture.team");
  const otherGrant = definition("fixture.same-team-other-grant");
  const department = definition("fixture.department");
  const { summary } = selectDashboardWidgets([
    result(team, { resultKey: "headcount" }),
    result(otherGrant, { resultKey: "headcount" }),
    result(department, {
      resultKey: "headcount",
      scopeKey: "department:1",
      scopeLabel: "Operations",
      value: 10,
    }),
  ], definitions(team, otherGrant, department));
  assert.deepEqual(summary.map(({ scopeLabel, value }) => [scopeLabel, value]), [
    ["Team A", 0], ["Operations", 10],
  ]);
});

test("unavailable metrics are omitted without masking an authorized zero", () => {
  const widget = definition("fixture.card");
  const { summary } = selectDashboardWidgets([
    result(widget, { value: null }),
    result(widget, { value: NaN }),
    result(widget, { value: " " }),
    result(widget, { value: 0 }),
  ], definitions(widget));
  assert.deepEqual(summary.map(({ value }) => value), [0]);
});

test("a multi-destination item only links to the independently authorized queue", () => {
  const widget = definition("fixture.attention", "attention_item");
  const permissionCode = binding.destinations.accounts.permissionCode;
  const { attention, actions } = selectDashboardWidgets([
    result(widget, { destinationId: "accounts" }),
    result(widget, { destinationId: "directory", permissionCode }),
    result(widget, { destinationId: "accounts", permissionCode }),
  ], definitions(widget));
  assert.deepEqual(attention.map(({ to, label }) => [to, label]), [["/accounts", "Accounts queue"]]);
  assert.deepEqual(actions, []);
});

test("the page preserves authorized order before applying the section limits", () => {
  const summary = definition("fixture.card");
  const attention = definition("fixture.attention", "attention_item");
  const action = definition("fixture.action", "quick_action");
  const candidates = [summary, attention, action].flatMap((widget) =>
    Array.from({ length: 8 }, (_, index) => result(widget, {
      resultKey: String(index), scopeLabel: `Scope ${index}`,
    })),
  );
  const selected = selectDashboardWidgets(candidates, definitions(summary, attention, action));
  assert.deepEqual(selected.summary.map(({ scopeLabel }) => scopeLabel), [0, 1, 2, 3, 4, 5].map((i) => `Scope ${i}`));
  assert.deepEqual(selected.attention.map(({ scopeLabel }) => scopeLabel), ["Scope 0", "Scope 1", "Scope 2"]);
  assert.deepEqual(selected.actions.map(({ scopeLabel }) => scopeLabel), ["Scope 0", "Scope 1", "Scope 2"]);
});
