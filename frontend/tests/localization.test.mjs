import test from "node:test";
import assert from "node:assert/strict";
import { displayCode, moduleLabel, roleLabel, auditValue } from "../src/locale/labels.ts";
import { permissionLabel } from "../src/locale/permissions.ts";
import { formatDate, formatNumber, formatUtc } from "../src/utils/format.ts";
import { ApiRequestError, errorMessage } from "../src/api/client.ts";

test("display codes are contextual and retain unknown values", () => {
  const labels = {
    TEAM_MANAGER: "Quản lý nhóm", DEPARTMENT_MANAGER: "Quản lý phòng ban",
    SYSTEM_OWNER: "Chủ sở hữu hệ thống", HR_SPECIALIST: "Chuyên viên nhân sự",
    HR_MANAGER: "Trưởng bộ phận nhân sự", SELF: "Bản thân", TEAM: "Nhóm",
    DEPARTMENT: "Phòng ban", ORGANIZATION: "Toàn tổ chức", ACTIVE: "Đang hoạt động",
    INACTIVE: "Ngừng hoạt động", LOCKED: "Đã khóa", DISABLED: "Đã vô hiệu hóa",
    PENDING_ACTIVATION: "Chờ kích hoạt", UNKNOWN_CODE: "UNKNOWN_CODE",
  };
  for (const [code, label] of Object.entries(labels)) assert.equal(displayCode(code), label);
  assert.equal(moduleLabel("ORGANIZATION"), "Cơ cấu tổ chức");
});

test("built-in labels never replace edited names, custom names or descriptions", () => {
  assert.equal(roleLabel("HR_MANAGER", "HR Manager"), "Trưởng bộ phận nhân sự");
  assert.equal(roleLabel("HR_MANAGER", "Regional HR"), "Regional HR");
  assert.equal(roleLabel("CUSTOM", "HR Manager"), "HR Manager");
  assert.equal(auditValue("description", "ACTIVE"), "ACTIVE");
  assert.equal(auditValue("scope", "SELF"), "Bản thân");
  assert.equal(permissionLabel("team.create", "New team"), "Thêm mới nhóm");
  assert.equal(permissionLabel("team.create_protected", "Custom"), "Custom");
  assert.equal(permissionLabel("unknown.code"), "unknown.code");
});

test("localized field feedback leaves the API detail, field keys, status and retry intact", () => {
  const message = "This record has changed. Reload it before saving again.";
  const fieldErrors = { name: "size must be between 1 and 150", other: "Fixture detail" };
  const conflict = new ApiRequestError(409, { message, fieldErrors });
  assert.match(errorMessage(conflict), /Bản ghi đã thay đổi/);
  assert.equal(conflict.status, 409);
  assert.equal(conflict.message, message);
  assert.deepEqual(conflict.fieldMessages, { name: "Độ dài phải từ 1 đến 150 ký tự.", other: "Fixture detail" });
  assert.equal(conflict.fieldErrors.name, "size must be between 1 and 150");
  assert.match(errorMessage(new ApiRequestError(429, { message: "Chi tiết" }, 30)), /Chi tiết.*30 giây/);
  assert.match(errorMessage(new ApiRequestError(403)), /không có quyền/);
});

test("Vietnamese date and number display respects UTC audit timestamps", () => {
  assert.equal(formatDate("2026-10-09"), "09/10/2026");
  assert.equal(formatNumber(12345.5), "12.345,5");
  assert.equal(formatUtc("2026-10-09T23:00:00"), new Date("2026-10-09T23:00:00Z").toLocaleString("vi-VN", { timeZone: "UTC" }));
});
