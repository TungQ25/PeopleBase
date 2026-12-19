import test from "node:test";
import assert from "node:assert/strict";
import { checkLines, creditAction, overtimeDuration } from "../src/pages/overtime/model.ts";
import { conversionContexts, decimal, policyStatus, validatePolicyWindow } from "../src/pages/overtime/policyModel.ts";
import { postLoginPath } from "../src/routes/navigation.ts";
import { businessClockInstant } from "../src/utils/localDateTime.ts";
const line = (startTime, endTime, workDate = "2026-12-21") => ({
  startTime,
  endTime,
  workDate,
});
test("manual confirmation uses the work timezone and rejects ambiguous local times", () => {
  assert.equal(businessClockInstant("2026-12-18", "20:30", "Asia/Ho_Chi_Minh"), "2026-12-18T13:30:00.000Z");
  assert.equal(businessClockInstant("2026-12-18", "06:00", "Asia/Kathmandu"), "2026-12-18T00:15:00.000Z");
  assert.throws(() => businessClockInstant("2026-10-25", "01:30", "Europe/London"), /không xác định duy nhất/);
  assert.throws(() => businessClockInstant("2026-12-18", "24:00", "Asia/Ho_Chi_Minh"), /không hợp lệ/);
});
test("OT display distinguishes absent and zero durations and preserves fractional seconds", () => {
  assert.equal(overtimeDuration(null), "—");
  assert.equal(overtimeDuration(0), "0 phút");
  assert.equal(overtimeDuration(3600+45*60+0.000001), "1 giờ 45 phút 0,000001 giây");
});
test("OT rejects cross-midnight and overlap while allowing adjacent times", () => {
  assert.throws(() => checkLines([line("20:00", "06:00")]));
  assert.throws(() =>
    checkLines([line("18:00", "20:00"), line("19:00", "21:00")]),
  );
  assert.equal(
    checkLines([
      line("18:00", "19:00"),
      line("19:00", "21:00"),
      line("18:00", "19:00", "2026-12-22"),
    ]).length,
    3,
  );
});
test("OT compares intervals exactly when a stored time includes seconds", () => {
  assert.doesNotThrow(() => checkLines([line("18:00", "19:00:00"), line("19:00", "20:00")]));
  assert.throws(() => checkLines([line("18:00", "19:00:00.000001"), line("19:00", "20:00")]), /trùng nhau/);
  assert.throws(() => checkLines([line("19:00", "19:00:00")]), /sau giờ bắt đầu/);
});
test("OT policy windows use half-open microsecond boundaries per schedule, day and benefit", () => {
  const window = { scheduleId: 1, dayContext: "NORMAL_WORKING_DAY", compensationType: "PAID", startTime: "06:00", endTime: "09:00" };
  const adjacent = { ...window, startTime: "09:00", endTime: "22:00" };
  assert.doesNotThrow(() => validatePolicyWindow(adjacent, [window]));
  assert.throws(() => validatePolicyWindow({ ...adjacent, startTime: "08:59:59.999999" }, [window]), /chồng/);
  assert.throws(() => validatePolicyWindow({ ...window, startTime: "05:59:59.999999" }, []), /06:00/);
  assert.throws(() => validatePolicyWindow({ ...window, endTime: "06:29:59.999999" }, [], 30), /tối thiểu/);
  const comp = { ...window, compensationType: "COMPENSATORY_LEAVE" };
  assert.doesNotThrow(() => validatePolicyWindow(comp, [window]));
  assert.deepEqual(conversionContexts([window, comp, { ...comp, scheduleId: 2 }]), ["NORMAL_WORKING_DAY"]);
});
test("OT policy preserves decimal precision and honors exclusive effective end dates", () => {
  assert.equal(decimal("12345678,123456789012"), "12345678.123456789012");
  assert.throws(() => decimal("0"), /dương/);
  assert.throws(() => decimal("1.1234567890123"), /thập phân/);
  const policy = { effectiveFrom: "2027-01-01", effectiveTo: "2027-02-01" };
  assert.equal(policyStatus(policy, "2026-12-31"), "Sắp hiệu lực");
  assert.equal(policyStatus(policy, "2027-01-01"), "Đang áp dụng");
  assert.equal(policyStatus(policy, "2027-02-01"), "Hết hiệu lực");
});
test("OT credit checks delta, blocks repeats and separates reductions", () => {
  assert.equal(creditAction(3600, 0, false, true, false), "credits");
  assert.equal(creditAction(60, 300, false, true, false), "reconciliations");
  assert.equal(creditAction(0, 3600, false, true, true), null);
  assert.equal(creditAction(3600, 0, true, true, true), null);
  assert.equal(creditAction(-3600, 3600, false, true, false), null);
  assert.equal(
    creditAction(-3600, 3600, false, false, true),
    "reconciliations",
  );
});
test("OT personal eligibility and management scope remain separate", () => {
  const self = [{ permission: "overtime.view", scope: "SELF" }];
  const context = { linkedEmployee: true, personalWorkflowsSupported: true };
  assert.equal(postLoginPath("/my-overtime", self, context), "/my-overtime");
  assert.equal(
    postLoginPath("/my-overtime", self, {
      ...context,
      personalWorkflowsSupported: false,
    }),
    "/dashboard",
  );
  assert.equal(postLoginPath("/overtime", self, context), "/dashboard");
  assert.equal(postLoginPath("/overtime", [{ permission:"overtime.manage_policy", scope:"TEAM" }], context), "/dashboard");
  assert.equal(postLoginPath("/overtime", [{ permission:"overtime.manage_policy", scope:"ORGANIZATION" }], context), "/overtime");
  assert.equal(
    postLoginPath(
      "/overtime",
      [{ permission: "overtime.view", scope: "TEAM" }],
      context,
    ),
    "/overtime",
  );
});
