import test from "node:test";
import assert from "node:assert/strict";
import { publishedDetail, visible, readId } from "../src/pages/payroll/selfSlip.ts";
import { postLoginPath } from "../src/routes/navigation.ts";
test("direct payslip links require SELF and personal workflows", () => {
  const path = "/my-payslips?id=3";
  for (const scope of ["SELF", "TEAM", "ORGANIZATION"])
    for (const supported of [true, false]) {
      assert.equal(
        postLoginPath(
          path,
          [{ permission: "payslip.view_self", scope }],
          { linkedEmployee: true, personalWorkflowsSupported: supported },
          false,
        ),
        supported && scope === "SELF" ? path : "/dashboard",
      );
    }
  assert.equal(
    postLoginPath(
      path,
      [{ permission: "payroll.publish", scope: "ORGANIZATION" }],
      { personalWorkflowsSupported: true },
      false,
    ),
    "/dashboard",
  );
});
test("self detail must match employee, slip and selected approved run", () => {
  const v = {
    employeeId: 1,
    payslipId: 3,
    runStatus: "APPROVED",
    selected: true,
    complete: true,
  };
  assert.ok(visible(v, 1, 3));
  for (const change of [
    { employeeId: 2 },
    { payslipId: 4 },
    { selected: false },
    { complete: false },
    { runStatus: "SUPERSEDED" },
  ])
    assert.equal(visible({ ...v, ...change }, 1, 3), false);
});
test("reject invalid direct payslip ids", () => {
  assert.equal(readId("3"), 3);
  for (const id of ["0", "-1", "3/document", "1.2", "1e2", "9007199254740993"])
    assert.equal(readId(id), null);
});

test("the personal detail and download require a verifiable published revision", () => {
  const v = { employeeId: 1, payslipId: 3, runStatus: "APPROVED", selected: true, complete: true };
  const document = { revision: 2, publishedAt: "2026-12-21T06:00:00Z" };
  assert.ok(publishedDetail(v, document, 1, 3));
  assert.equal(publishedDetail(v, document, 2, 3), false);
  assert.equal(publishedDetail(v, document, 1, 4), false);
  for (const invalid of [null, { ...document, revision: 0 }, { ...document, revision: 1.5 },
    { ...document, publishedAt: "missing" }]) {
    assert.equal(publishedDetail(v, invalid, 1, 3), false);
  }
});
