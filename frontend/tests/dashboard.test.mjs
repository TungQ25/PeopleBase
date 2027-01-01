import assert from "node:assert/strict";
import { test } from "node:test";
import catalog from "../src/dashboard/widgetCatalog.json" with { type: "json" };
import { selectDashboardWidgets } from "../src/dashboard/widgets.ts";
import { confirmedOvertime, todayAttendance } from "../src/dashboard/workMetrics.ts";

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

test("work widgets accept only their approved permission and destination", () => {
  const approved = new Map([
    ["card.active-employees.organization", ["employee.view", "/reports?report=people&population=ACTIVE"]],
    ["card.active-employees.role_default_scope", ["employee.view", "/reports?report=people&population=ACTIVE"]],
    ["card.headcount.role_default_scope", ["employee.view", "/reports?report=people&population=EMPLOYED"]],
    ["card.expiring-contracts.role_default_scope", ["contract.view", "/reports?report=contracts&expiringSoon=true"]],
    ["card.today-s-attendance.self", ["attendance.view", "/my-attendance"]],
    ["card.leave-balance.self", ["leave.view", "/my-leave"]],
    ["card.confirmed-overtime.self", ["overtime.view", "/my-overtime"]],
    ["action.my-attendance.self", ["attendance.view", "/my-attendance"]],
    ["action.request-leave.self", ["leave.create", "/my-leave?action=create"]],
    ["action.request-overtime.self", ["overtime.create", "/my-overtime?action=create"]],
    ["task.assigned-leave-ot-approvals.team", ["leave.approve_manager", "/leave-approvals?assigned=me"]],
    ["task.assigned-hr-approvals.role_default_scope", ["leave.approve_hr", "/leave-approvals?assigned=me&stage=hr"]],
    ["card.attendance-period.role_default_scope", ["attendance.view", "/work-schedules?tab=periods"]],
    ["card.pending-ot-requests.team", ["overtime.approve", "/overtime?tab=approval"]],
    ["card.payroll-period.role_default_scope", ["payroll.view", "/payroll?status=OPEN"]],
    ["action.compensation-policies.role_default_scope", ["payroll.view", "/payroll-policies"]],
    ["action.prepare-payroll.role_default_scope", ["payroll.lock_input", "/payroll?status=OPEN"]],
    ["card.total-accounts.system_owner_business_constraints", ["account.view", "/accounts"]],
    ["card.active-accounts.system_owner_business_constraints", ["account.view", "/accounts?status=ACTIVE"]],
    ["card.pending-activation.system_owner_business_constraints", ["account.view", "/accounts?status=PENDING_ACTIVATION"]],
    ["card.locked-accounts.system_owner_business_constraints", ["account.view", "/accounts?status=LOCKED"]],
    ["card.management-levels.system_owner_business_constraints", ["role.view", "/management-levels"]],
    ["card.active-roles.system_owner_business_constraints", ["role.view", "/access?active=true"]],
    ["action.manage-accounts.system_owner_business_constraints", ["account.view", "/accounts"]],
    ["action.management-levels.system_owner_business_constraints", ["role.view", "/management-levels"]],
    ["action.roles-permissions.system_owner_business_constraints", ["role.view", "/access"]],
  ]);
  assert.equal(catalog.widgets.length, 105);
  assert.equal(new Set(catalog.widgets.map(({ id }) => id)).size, 105);
  const held = catalog.widgets.filter(({ binding }) => binding === null);
  assert.equal(held.length, catalog.widgets.length - approved.size - 1);
  const empty = { summary: [], attention: [], actions: [] };
  assert.deepEqual(selectDashboardWidgets(held.map((widget) => result(widget))), empty);
  for (const [id, [permissionCode, to]] of approved) {
    const widget = catalog.widgets.find((item) => item.id === id);
    const candidate = result(widget, { destinationId: "source", permissionCode });
    const visible = selectDashboardWidgets([candidate]);
    assert.deepEqual(Object.values(visible).flat().map((item) => item.to), [to]);
    assert.deepEqual(selectDashboardWidgets([{ ...candidate, permissionCode: "other" }]), empty);
  }
});

test("the OT attention item only opens the OT queue with its own permission", () => {
  const widget = catalog.widgets.find(item => item.id === "task.assigned-leave-ot-approvals.team");
  const candidate = result(widget, { destinationId: "overtime", permissionCode: "overtime.approve" });
  assert.equal(selectDashboardWidgets([candidate]).attention[0]?.to, "/overtime?tab=approval");
  assert.deepEqual(selectDashboardWidgets([{ ...candidate, permissionCode: "leave.approve_manager" }]).attention, []);
});

test("reports use the destination binding for the actual source permission", () => {
  const widget = catalog.widgets.find(item => item.id === "action.view-reports.organization");
  for (const permissionCode of ["attendance.view", "leave.view", "overtime.view", "payroll.view_report"]) {
    const candidate = result(widget, { destinationId: permissionCode, permissionCode });
    assert.equal(selectDashboardWidgets([candidate]).actions[0]?.to, "/reports");
    assert.deepEqual(selectDashboardWidgets([{ ...candidate, permissionCode: "payroll.view" }]).actions, []);
  }
});

test("missing attendance and an outdated calculation never supply shift details", () => {
  const businessDate = "2026-12-08";
  const missing = todayAttendance({ businessDate, today: { attendance: null } });
  assert.deepEqual(missing, { value: "Chưa có kết quả", detail: "08/12/2026" });
  const calculation = { current: false, results: [{ slot: "MORNING_SHIFT", requirement: "NOT_REQUIRED" }] };
  const stale = todayAttendance({ businessDate, today: { attendance: { status: "CALCULATED", calculation } } });
  assert.equal(stale.detail, missing.detail);
});

test("confirmed zero overtime is distinct from missing confirmation and missing contract data", () => {
  assert.equal(confirmedOvertime(0, 0), "Chưa có xác nhận");
  assert.equal(confirmedOvertime(1, 0), "0 phút");
  assert.equal(confirmedOvertime(2, 3900), "1 giờ 5 phút");
  assert.equal(confirmedOvertime(undefined, 0), undefined);
});

test("today's attendance keeps exemption, incomplete results and stale data separate", () => {
  const calculation = { current: true, results: [
    { slot: "MORNING_SHIFT", requirement: "NOT_REQUIRED", completion: "NO_ATTENDANCE", presence: null },
    { slot: "AFTERNOON_SHIFT", requirement: "REQUIRED", completion: "INCOMPLETE", presence: null },
  ] };
  const overview = { businessDate: "2026-12-08", today: { attendance: { status: "CALCULATED", calculation } } };
  assert.equal(todayAttendance(overview).detail,
    "08/12/2026 · Ca sáng Không yêu cầu · Ca chiều Cần chấm công / Thiếu lượt");
  overview.today.attendance.status = "STALE";
  assert.deepEqual(todayAttendance(overview), { value: "Nguồn đã thay đổi", detail: "08/12/2026" });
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
