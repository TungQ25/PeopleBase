import assert from "node:assert/strict";
import { test } from "node:test";
import { visibleNavigation, navigationHeading, navigationItems, navigationCatalog, navigationState, postLoginPath } from "../src/routes/navigation.ts";
import { canOpenRoute } from "../src/routes/permissions.ts";

const grant = (permission, scope = "ORGANIZATION", source = "ANY_CUSTOM_SOURCE") => ({ permission, scope, source });
const leaves = grants => visibleNavigation(grants).flatMap(section => section.items.flatMap(item => item.children ?? [item]));
const ids = grants => leaves(grants).map(item => item.id);
const self = [grant("employee.view_self", "SELF", "EMPLOYEE")];
const specialist = [...self, ...["account.view", "account.provision", "account.resend_activation"].map(p => grant(p, "ORGANIZATION", "HR_SPECIALIST"))];
const manager = [...specialist, ...["account.lock", "account.unlock", "account.disable", "account.revoke_sessions", "role.view"].map(p => grant(p, "ORGANIZATION", "HR_MANAGER"))];

test("attendance, leave and payroll groups show only authorized links with distinct icons", () => {
  const grants = [grant("attendance.view", "TEAM"), grant("leave.view", "TEAM"),
    grant("leave.approve_manager", "TEAM"), grant("payroll.view_plan_assignment", "TEAM")];
  const groups = visibleNavigation(grants).flatMap(section => section.items)
    .filter(item => ["attendance", "leave-management", "payroll"].includes(item.id));
  assert.deepEqual(groups.map(group => [group.icon, group.children.map(child => [child.to, child.icon])]), [
    ["calendarDays", [["/attendance", "calendar"]]],
    ["clipboardCheck", [["/leave-approvals", "tasks"]]],
    ["wallet", [["/payroll-policies", "wallet"]]],
  ]);
  assert.equal(postLoginPath("/payroll", grants), "/dashboard");
  assert.equal(postLoginPath("/work-schedules", grants), "/dashboard");
  assert.equal(postLoginPath("/leave-balances", grants), "/dashboard");
});

test("approved HR defaults add Account & Access menus without granting unrelated modules", () => {
  assert.deepEqual(ids(self), ["overview", "profile", "temporary-inactive"]);
  assert.deepEqual(ids(specialist), ["overview", "profile", "temporary-inactive", "accounts"]);
  assert.deepEqual(ids(manager), ["overview", "profile", "temporary-inactive", "accounts", "management-levels", "roles"]);
  const renamed = manager.map(g => ({ ...g, source: "LEGITIMATELY_DELEGATED_CUSTOM_ROLE" }));
  assert.deepEqual(ids(renamed), ids(manager));
});

test("organization and access parent sections disappear when they have no authorized children", () => {
  assert.deepEqual(visibleNavigation(undefined), []);
  assert.deepEqual(visibleNavigation([]).map(s => s.id), ["workspace"]);
  assert.deepEqual(visibleNavigation(self).map(s => s.id), ["workspace", "personal", "hr"]);
  const scoped = [...self, grant("employee.view", "TEAM"), grant("role.view", "SELF")];
  assert.deepEqual(ids(scoped), ["overview", "profile", "employees", "departments", "temporary-inactive", "reports"]);
  assert.deepEqual(visibleNavigation(scoped).find(s => s.id === "system").items.map(i => i.id), ["reports"]);
});

test("resignation history needs a linked eligible employee or both scoped management grants", () => {
  const eligible = { linkedEmployee: true, personalWorkflowsSupported: true };
  const view = grant("lifecycle.view", "ORGANIZATION");
  const profile = grant("employee.view", "TEAM");
  assert.equal(postLoginPath("/my-resignation/5", self, eligible, false), "/my-resignation/5");
  assert.equal(postLoginPath("/my-resignation", [view], eligible, true), "/dashboard");
  assert.equal(postLoginPath("/my-resignation/5", self), "/dashboard");
  assert.equal(postLoginPath("/resignations/5", self, eligible), "/dashboard");
  assert.equal(postLoginPath("/resignations", [view]), "/dashboard");
  assert.equal(postLoginPath("/resignations", [profile, grant("lifecycle.view", "SELF")]), "/dashboard");
  assert.equal(postLoginPath("/resignations/5", [profile, view]), "/resignations/5");
  assert.equal(postLoginPath("/resignations/0", [profile, view]), "/dashboard");
});

test("resignation tasks require both read grants and the scope of the decision permission", () => {
  const team = [grant("lifecycle.view", "TEAM"), grant("employee.view", "TEAM")];
  const hr = grant("resignation.decide_hr");
  assert(!canOpenRoute([team[0], hr], "tasks"));
  assert(!canOpenRoute([team[1], hr], "tasks"));
  assert(!canOpenRoute([...team, grant("resignation.decide_manager", "SELF")], "tasks"));
  assert(!canOpenRoute([...team, grant("resignation.decide_hr", "TEAM"), grant("employee.view")], "tasks"));
  assert(canOpenRoute([...team, grant("resignation.decide_manager", "TEAM")], "tasks"));
  assert(canOpenRoute([...team, hr], "tasks"));
});

test("temporary inactivity separates personal history, scoped management and decision tasks", () => {
  const team = [grant("lifecycle.view", "TEAM"), grant("employee.view", "TEAM")];
  assert(canOpenRoute(self, "temporaryInactive"));
  assert(!canOpenRoute(self, "tasks"));
  assert(!canOpenRoute([team[0]], "temporaryInactive"));
  assert(!canOpenRoute([team[1]], "temporaryInactive"));
  assert(canOpenRoute(team, "temporaryInactive"));
  assert(!canOpenRoute([...team, grant("temporary_inactive.decide_manager", "SELF")], "tasks"));
  assert(canOpenRoute([...team, grant("temporary_inactive.decide_manager", "TEAM")], "tasks"));
  assert(canOpenRoute([...team, grant("temporary_inactive.decide_hr")], "tasks"));
});

test("each same-source permission/scope is checked without borrowing broader scope", () => {
  const split = [grant("role.view", "SELF"), grant("account.view", "ORGANIZATION")];
  assert.deepEqual(ids(split), ["overview", "accounts"]);
  assert(!canOpenRoute(split, "access"));
  assert(!canOpenRoute([grant("employee.view_self", "ORGANIZATION")], "profile"));
  assert(canOpenRoute(self, "profile"));
});

test("implemented and unfinished destinations share guards; authorized Management Levels has a route", () => {
  for (const grants of [[], self, specialist, manager, [grant("organization.view"), grant("role.view"), grant("account.view"), grant("employee.view")]]) {
    for (const item of leaves(grants)) {
      assert(canOpenRoute(grants, item.route));
      if (item.availability === "implemented") assert.equal(postLoginPath(item.to, grants), item.to);
    }
  }
  const unavailable = leaves(manager).find(item => item.id === "management-levels");
  assert.equal(unavailable.uiId, "UI-35");
  assert.equal(unavailable.to, "/management-levels");
  assert.equal(navigationState(manager, unavailable), "enabled");
  assert(!ids(specialist).includes("management-levels"));
  assert(!ids(manager).includes("payroll"));
});

test("full navigation catalog keeps genuinely unmapped bindings and HOLD closed", () => {
  assert.equal(navigationCatalog.length, 6);
  assert.equal(navigationItems.length, 31);
  assert.equal(new Set(navigationItems.map(i => i.id)).size, navigationItems.length);
  assert.equal(new Set(navigationItems.map(i => i.to)).size, navigationItems.length);
  for (const item of navigationItems.filter(i => i.bindingStatus === "UNMAPPED_DO_NOT_GRANT")) {
    assert.equal(navigationState(manager, item), "hidden");
    assert.equal(item.route, undefined);
    assert.equal(postLoginPath(item.to, manager), "/dashboard");
    assert.equal(navigationState(manager, { ...item, availability: "implemented", route: "accounts" }), "hidden");
  }
  assert.equal(navigationState(manager, { ...navigationItems.find(i => i.id === "accounts"), availability: "hold" }), "hidden");
  assert.equal(navigationState(specialist, navigationItems.find(i => i.id === "management-levels")), "hidden");
  const unknown = { ...navigationItems.find(i => i.id === "accounts"), bindingStatus: "UNMAPPED_DO_NOT_GRANT" };
  assert.equal(navigationState(manager, unknown, undefined, undefined, true), "hidden");
});

test("verified Assignment read navigation uses the implemented UI29 module", () => {
  const item = navigationItems.find(i => i.id === "kpi-reviews");
  const actor = [grant("kpi.view", "ORGANIZATION")];
  assert.equal(item.availability, "implemented");
  assert.equal(item.uiId, "UI-29");
  assert.equal(navigationState(actor, item), "enabled");
  assert.equal(postLoginPath("/kpi-reviews", actor), "/kpi-reviews");
  assert.equal(navigationState([], item), "hidden");
});

test("E04 requires both linkedEmployee and contract.view SELF independently from H03", () => {
  const personal = navigationItems.find(i => i.id === "my-contracts");
  const actor = [grant("contract.view", "SELF")];
  const context = { linkedEmployee: true };
  assert.equal(personal.availability, "implemented");
  assert.equal(navigationState(actor, personal, undefined, context), "enabled");
  assert.equal(postLoginPath("/my-contracts", actor, context), "/my-contracts");
  assert.equal(navigationState([], personal, undefined, context), "hidden");
  assert.equal(postLoginPath("/my-contracts", actor), "/dashboard");
  for (const scope of ["TEAM", "DEPARTMENT", "ORGANIZATION"]) {
    const mixed = [grant("contract.view", scope), grant("employee.view_self", "SELF")];
    assert.equal(postLoginPath("/my-contracts", mixed, context), "/dashboard");
    assert.equal(navigationState(mixed, personal, undefined, context), "hidden");
  }
  const both = [...actor, grant("contract.view", "ORGANIZATION")];
  assert.equal(postLoginPath("/my-contracts?id=201", both, context), "/my-contracts?id=201");
  assert.equal(postLoginPath("/contracts/201", both, context), "/contracts/201");
  assert.equal(postLoginPath("/my-contracts", both, { linkedEmployee: false }), "/dashboard");
});

test("contract directory and direct detail require a scoped management read grant", () => {
  const contracts = navigationItems.find(i => i.id === "contracts");
  const actor = [grant("contract.view", "ORGANIZATION")];
  assert.equal(contracts.availability, "implemented");
  assert.equal(navigationState(actor, contracts), "enabled");
  assert.equal(postLoginPath("/contracts", actor), "/contracts");
  assert.equal(navigationState([], contracts), "hidden");
  assert.equal(postLoginPath("/contracts/5", actor), "/contracts/5");
  assert.equal(postLoginPath("/contracts/0", actor), "/dashboard");
  assert.equal(postLoginPath("/contracts/5", [grant("employee.view"), grant("contract.view", "SELF")]), "/dashboard");
  assert.equal(postLoginPath("/contracts/5", []), "/dashboard");
});

test("H03 requires contract.view ORGANIZATION on the same grant after every session change", () => {
  const item = navigationItems.find(i => i.id === "contracts");
  const scoped = ["SELF", "TEAM", "DEPARTMENT"].map(scope => grant("contract.view", scope, scope));
  const other = grant("employee.view", "ORGANIZATION", "PROFILE");
  const manager = grant("contract.view", "ORGANIZATION", "HR");
  const check = (grants, allowed) => {
    assert.equal(ids(grants).includes("contracts"), allowed);
    assert.equal(navigationState(grants, item), allowed ? "enabled" : "hidden");
    assert.equal(canOpenRoute(grants, "contracts"), allowed);
    for (const path of ["/contracts", "/contracts/42?tab=summary"]) {
      assert.equal(postLoginPath(path, grants), allowed ? path : "/dashboard");
    }
  };
  for (const grant of scoped) check([grant, other], false);
  check([...scoped, other, manager], true);
  check([...scoped, other], false);
  check(undefined, false);
});

test("verified personal performance is available without preview and HOLD stays closed", () => {
  const performance = navigationItems.find(i => i.id === "my-performance");
  const context = { linkedEmployee: true, personalWorkflowsSupported: true };
  const actor = [grant("kpi.view", "SELF")];
  assert.equal(performance.bindingStatus, "VERIFIED");
  assert.equal(navigationState(actor, performance, undefined, context, false), "enabled");
  assert.equal(navigationState(actor, performance, undefined, context, true), "enabled");
  assert.equal(navigationState(actor, { ...performance, availability: "hold" }, undefined, context, true), "hidden");
  assert.equal(postLoginPath("/my-performance", actor, context, true), "/my-performance");
  assert.equal(postLoginPath("/my-performance", actor, context, false), "/my-performance");
});

test("Backend eligibility is required for verified and preview personal workflows", () => {
  const leave = navigationItems.find(i => i.id === "my-leave");
  const eligible = { linkedEmployee: true, personalWorkflowsSupported: true };
  assert.equal(leave.bindingStatus, "VERIFIED");
  assert.equal(postLoginPath("/my-leave", [grant("leave.create", "SELF")], eligible, true), "/dashboard");
  assert.equal(postLoginPath("/my-leave", [grant("leave.view", "SELF")], eligible, false), "/my-leave");
  const actor = [grant("leave.view", "SELF"), grant("payslip.view_self", "SELF"), grant("kpi.view", "ORGANIZATION"), grant("lifecycle.view", "ORGANIZATION"), grant("employee.view_self", "SELF")];
  for (const id of ["my-leave", "my-payslips", "my-resignation"]) {
    const item = navigationItems.find(i => i.id === id);
    assert.equal(navigationState(actor, item, undefined, undefined, true), "hidden");
    assert.equal(navigationState(actor, item, undefined, { linkedEmployee: true, personalWorkflowsSupported: false }, true), "hidden");
    assert.equal(navigationState(actor, item, undefined, { linkedEmployee: true, personalWorkflowsSupported: true }, true), "enabled");
  }
});

test("preview uses the matching grant scope and deduplicates overlapping sources", () => {
  const item = navigationItems.find(i => i.id === "payroll-management");
  assert.equal(navigationState([grant("payroll.view", "SELF"), grant("employee.view", "ORGANIZATION")], item, undefined, undefined, true), "hidden");
  const actor = [grant("payroll.view", "ORGANIZATION", "CUSTOM_A"), grant("payroll.view", "ORGANIZATION", "CUSTOM_B")];
  assert.equal(visibleNavigation(actor, undefined, true).flatMap(s => s.items.flatMap(i => i.children ?? [i])).filter(i => i.id === item.id).length, 1);
});

test("form routes respect module availability without requiring unrelated directory read permission", () => {
  const employees = navigationItems.find(i => i.id === "employees");
  const creator = [grant("employee.create", "DEPARTMENT")];
  assert.equal(navigationState(creator, employees), "hidden");
  assert.equal(navigationState(creator, employees, "addEmployee"), "enabled");
  assert.equal(navigationState(creator, { ...employees, availability: "hold" }, "addEmployee"), "hidden");
  assert.equal(navigationState(creator, { ...employees, availability: "unimplemented" }, "addEmployee"), "enabled");
});

test("current catalog IDs/order, detail title and post-login Account URL are preserved", () => {
  const owner = ["organization.view", "role.view", "account.view", "employee.view"].map(p => grant(p));
  assert.deepEqual(ids(owner), ["overview", "employees", "departments", "positions", "reports", "accounts", "management-levels", "roles"]);
  assert.deepEqual(leaves(owner).map(i => i.uiId), ["UI-02", "UI-12", "UI-15", "UI-17", "UI-33", "UI-34", "UI-35", "UI-36"]);
  assert.deepEqual(navigationHeading("/accounts/123", visibleNavigation(manager)), {
    area: "Quản lý truy cập", title: "Quản lý tài khoản",
  });
  assert.deepEqual(navigationHeading("/change-password", visibleNavigation([])), {
    area: "Tài khoản", title: "Đổi mật khẩu",
  });
  assert.equal(postLoginPath("/accounts/123", specialist), "/accounts/123");
  assert.equal(postLoginPath("/accounts/123", self), "/dashboard");
});

test("header derives the area and title from enabled navigation", () => {
  const actor = [...self, grant("attendance.view", "SELF"), grant("payroll.view")];
  const linked = visibleNavigation(actor, { linkedEmployee: true });
  assert.deepEqual(navigationHeading("/MY-ATTENDANCE/", linked), { area: "Cá nhân", title: "Chấm công của tôi" });
  assert.deepEqual(navigationHeading("/payroll", linked), { area: "Lương & Phúc lợi", title: "Quản lý bảng lương" });
  assert.deepEqual(navigationHeading("/my-attendance", visibleNavigation(actor)), { area: null, title: "PeopleBase" });
  assert.deepEqual(navigationHeading("/payroll", visibleNavigation(self)), { area: null, title: "PeopleBase" });
  assert.deepEqual(navigationHeading("/payroll-unknown", linked), { area: null, title: "PeopleBase" });
});

test("reports use source permissions with management scope", () => {
  assert.equal(navigationItems.find(item => item.id === "reports").uiId, "UI-33");
  for (const source of ["attendance", "leave", "overtime"]) {
    assert.equal(postLoginPath("/reports", [grant(source + ".view","TEAM")], null, false), "/reports");
    assert.equal(postLoginPath("/reports", [grant(source + ".view","SELF")], null, false), "/dashboard");
  }
  assert.equal(postLoginPath("/reports", [grant("payroll.view","ORGANIZATION")], null, false), "/dashboard");
});

test("self visibility requires linked employee, management needs scope on the same grant", () => {
  const grants = [grant("attendance.view", "SELF"), grant("leave.view", "ORGANIZATION")];
  assert.equal(postLoginPath("/my-attendance", grants), "/dashboard");
  const context = {linkedEmployee:true, personalWorkflowsSupported:false};
  assert.equal(postLoginPath("/my-attendance", grants, context), "/my-attendance");
  assert.equal(postLoginPath("/attendance", grants, context), "/dashboard");
  assert.equal(postLoginPath("/attendance", [grant("attendance.view","TEAM")]), "/attendance");
  assert.equal(postLoginPath("/my-leave", [grant("leave.view", "SELF")], context, true), "/dashboard");
  assert.equal(visibleNavigation([], context).some(section => section.items.some(i => i.id === "attendance")), false);
});
