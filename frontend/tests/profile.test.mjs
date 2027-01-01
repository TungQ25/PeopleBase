import assert from "node:assert/strict";
import { test } from "node:test";
import { employeeApi } from "../src/api/peoplebase.ts";
import { canEditContact, contactErrors, contactFailure, contactPayload, profileQuickLinks } from "../src/pages/profileModel.ts";

const grant = (permission, scope = "SELF") => ({ permission, scope, source: "EMPLOYEE" });
const account = (grants = []) => ({ employeeId: 102, status: "ACTIVE", grants,
  navigationContext: { linkedEmployee: true, personalWorkflowsSupported: true } });
const employee = { id: 102, status: "ACTIVE", onboardingClosedAt: null, phone: "123", address: "Lab", avatarAssetId: 45, version: 7 };

test("profile links require each destination's real SELF grant, availability and eligibility", () => {
  assert.deepEqual(profileQuickLinks(account()), []);
  assert.deepEqual(profileQuickLinks(account([grant("contract.view", "ORGANIZATION"), grant("payslip.view_self", "TEAM")])), []);
  const all = account([grant("attendance.view"), grant("leave.view"), grant("contract.view"), grant("payslip.view_self")]);
  assert.deepEqual(profileQuickLinks(all).map(x => x.to), ["/my-attendance", "/my-leave", "/my-contracts", "/my-payslips"]);
  assert.deepEqual(profileQuickLinks({ ...all, employeeId: null }), []);
  assert.deepEqual(profileQuickLinks({ ...all, status: "LOCKED" }), []);
  assert.deepEqual(profileQuickLinks({ ...all, navigationContext: null }), []);
});

test("CEO personal eligibility preserves Attendance and Contracts without granting Leave or Payslips", () => {
  const ceo = { ...account([grant("attendance.view"), grant("leave.view"), grant("contract.view"), grant("payslip.view_self")]),
    managementLevel: "CEO", navigationContext: { linkedEmployee: true, personalWorkflowsSupported: false } };
  assert.deepEqual(profileQuickLinks(ceo).map(x => x.id), ["my-attendance", "my-contracts"]);
});

test("contact editing is independent of organization grants and becomes read only for inactive employment", () => {
  const writer = account([grant("employee.update_self")]);
  assert.equal(canEditContact(writer, employee), true);
  for (const status of ["TEMPORARILY_INACTIVE", "RESIGNED"]) assert.equal(canEditContact(writer, { ...employee, status }), false);
  assert.equal(canEditContact(writer, { ...employee, id: 103 }), false);
  assert.equal(canEditContact(writer, { ...employee, onboardingClosedAt: "2026-12-20T00:00:00Z" }), false);
  assert.equal(canEditContact(account([grant("employee.update_self", "ORGANIZATION")]), employee), false);
  assert.equal(canEditContact({ ...writer, status: "DISABLED" }, employee), false);
});

test("contact validation accepts ordinary phone text and enforces required lengths without inventing a phone policy", () => {
  assert.deepEqual(contactErrors(" +84 123 456 ", " Địa chỉ hiện tại "), {});
  assert.deepEqual(Object.keys(contactErrors("   ", " \n ")), ["phone", "address"]);
  assert.deepEqual(contactErrors("x".repeat(20), "x".repeat(500)), {});
  assert.deepEqual(Object.keys(contactErrors("x".repeat(21), "x".repeat(501))), ["phone", "address"]);
});

test("contact PUT preserves the pinned avatar and version and never copies identity or employment fields", () => {
  const source = { ...employee, personalEmail: "private@example.test", employeeId: 999, bankAccount: "not a self field" };
  assert.deepEqual(contactPayload(source, " 12345 ", " Địa chỉ ", false), { phone: "12345", address: "Địa chỉ", avatarAssetId: 45, version: 7 });
  assert.deepEqual(contactPayload(source, "12345", "Lab", true), { phone: "12345", address: "Lab", avatarAssetId: null, version: 7 });
  assert.equal(source.avatarAssetId, 45);
});

test("conflict and unknown write outcomes require revalidation while a field rejection remains correctable", () => {
  assert.equal(contactFailure(409), "conflict");
  for (const status of [0, 408, 500, 502, 503]) assert.equal(contactFailure(status), "uncertain");
  for (const status of [401, 403]) assert.equal(contactFailure(status), "denied");
  for (const status of [400, 422, 429]) assert.equal(contactFailure(status), "rejected");
});

test("SELF GET and PUT stay on employees/me and bind the initiating session, abort signal and private cache policy", async t => {
  const controller = new AbortController(); const seen = [];
  t.mock.method(globalThis, "fetch", async (url, options) => {
    assert.equal(new URL(url).pathname, "/api/employees/me");
    assert.equal(options.headers.get("Authorization"), "Bearer initiating-session");
    assert.equal(options.signal, controller.signal); assert.equal(options.cache, "no-store");
    seen.push(options.method ?? "GET");
    if (options.method === "PUT") assert.deepEqual(JSON.parse(options.body), contactPayload(employee, "123", "Lab", false));
    return Response.json(employee);
  });
  assert.equal((await employeeApi.me(controller.signal, "initiating-session")).id, 102);
  await employeeApi.updateMe(contactPayload(employee, "123", "Lab", false), controller.signal, "initiating-session");
  assert.deepEqual(seen, ["GET", "PUT"]);
});

test("SELF API propagates conflict, transport failure and a write-only receipt without retrying a write", async t => {
  let writes = 0;
  const fetch = t.mock.method(globalThis, "fetch", async () => { writes++; return Response.json({ message: "Conflict" }, { status: 409 }); });
  await assert.rejects(employeeApi.updateMe(contactPayload(employee, "123", "Lab", false)), error => error.status === 409);
  assert.equal(writes, 1);
  fetch.mock.mockImplementation(async () => { writes++; throw Error("isolated transport failure"); });
  await assert.rejects(employeeApi.updateMe(contactPayload(employee, "123", "Lab", false)), error => error.status === 0);
  assert.equal(writes, 2);
  fetch.mock.mockImplementation(async () => { writes++; return new Response(null, { status: 204 }); });
  assert.equal(await employeeApi.updateMe(contactPayload(employee, "123", "Lab", false)), undefined);
  assert.equal(writes, 3);
});
