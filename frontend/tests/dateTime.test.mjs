import test from "node:test";
import assert from "node:assert/strict";
import {
  parseValue,
  displayValue,
  timestamp,
} from "../src/utils/localDateTime.ts";
import { validateShift } from "../src/pages/schedules/dates.ts";

test("business dates keep day/month order and reject invalid calendar dates", () => {
  assert.equal(parseValue("04/01/2027", "date"), "2027-01-04");
  assert.equal(displayValue("2027-01-04", "date"), "04/01/2027");
  assert.equal(parseValue("02/2028", "month"), "2028-02");
  assert.equal(parseValue("29/02/2028", "date"), "2028-02-29");
  for (const invalid of [
    "29/02/2027",
    "31/04/2027",
    "01/13/2027",
    "2027-01-04",
  ])
    assert.equal(parseValue(invalid, "date"), "");
});
test("24-hour times and timestamps are independent of device region", () => {
  for (const ok of ["00:00", "12:00", "13:00", "23:59"])
    assert.equal(parseValue(ok, "time"), ok);
  for (const invalid of ["12:00 PM", "24:00", "23:60"])
    assert.equal(parseValue(invalid, "time"), "");
  assert.equal(timestamp("2027-01-03T17:00:00Z"), "04/01/2027, 00:00");
});
test("shift errors identify the specific invalid interval", () => {
  const shift = {
    startTime: "08:00",
    endTime: "12:00",
    checkinFrom: "07:30",
    checkinTo: "08:30",
    checkoutFrom: "11:30",
    checkoutTo: "12:30",
  };
  validateShift(shift);
  assert.throws(
    () => validateShift({ ...shift, endTime: "00:00" }),
    /Kết thúc ca/,
  );
  assert.throws(
    () => validateShift({ ...shift, checkinTo: "07:55" }),
    /bắt đầu ca/,
  );
  assert.throws(
    () => validateShift({ ...shift, checkoutFrom: "12:10" }),
    /kết thúc ca/,
  );
  assert.throws(
    () =>
      validateShift({
        ...shift,
        effectiveFrom: "2027-01-04",
        effectiveTo: "2027-01-04",
      }),
    /hiệu lực/,
  );
});

test("shift windows reject 24:00 and keep existing LocalTime precision", () => {
  const shift = {
    startTime: "08:00",
    endTime: "12:00",
    checkinFrom: "00:00",
    checkinTo: "08:00:00.000000",
    checkoutFrom: "12:00:00.000000",
    checkoutTo: "23:59",
  };
  assert.doesNotThrow(() => validateShift(shift));
  for (const endpoint of ["checkinTo", "checkoutTo"])
    assert.throws(() => validateShift({ ...shift, [endpoint]: "24:00" }), /24:00/);
  assert.throws(
    () => validateShift({ ...shift, checkoutFrom: "12:00:00.000001" }),
    /kết thúc ca/,
  );
});
