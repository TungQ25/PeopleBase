import { timestamp, parseValue } from "../../utils/localDateTime.ts";

const labels: Record<string, string> = {
  MORNING_SHIFT: "Ca sáng", AFTERNOON_SHIFT: "Ca chiều", CHECK_IN: "Giờ vào", CHECK_OUT: "Giờ ra",
  OPEN: "Đang mở", REVIEWING: "Đang rà soát", FINALIZED: "Đã chốt", REOPENED: "Đã mở lại",
  COMPLETE: "Đủ lượt", INCOMPLETE: "Thiếu lượt", NO_ATTENDANCE: "Chưa có lượt",
  ATTENDED: "Có mặt", ABSENT: "Vắng", EXCUSED_LEAVE: "Nghỉ được duyệt", NOT_REQUIRED: "Không yêu cầu",
  REQUIRED: "Cần chấm công", LATE: "Đi muộn", EARLY_LEAVE: "Về sớm",
  CALCULATED: "Đã tính", NOT_CALCULATED: "Chưa tính", STALE: "Nguồn đã thay đổi",
  PENDING_SHIFT_END: "Chờ kết thúc ca", PENDING_SOURCE: "Chờ nguồn hợp lệ",
  MANUAL: "Ghi thủ công", SELF_CHECKIN: "Tự chấm công", ACTIVE: "Đang hoạt động", PENDING: "Chờ xử lý",
  DRAFT: "Bản nháp", APPROVED: "Đã duyệt", REJECTED: "Từ chối", CANCELLED: "Đã hủy", REVOKED: "Đã thu hồi",
  MATCHED: "Khớp ca", UNMATCHED: "Chưa khớp ca", UNSCHEDULED_ATTENDANCE: "Chấm công ngoài lịch",
  VOIDED: "Đã hủy hiệu lực", EXCLUDED: "Đã loại khỏi tính công", OUT_OF_DAY: "Ngoài ngày công", NOT_MATCHED: "Chưa khớp ca",
  SCHEDULED: "Cần chấm công", EXCUSED: "Được miễn theo nguồn hợp lệ",
  LEAVE_ATTENDANCE_CONFLICT: "Xung đột nghỉ và chấm công", HOLIDAY: "Ngày nghỉ công ty",
  PENDING_MISSING_ATTENDANCE: "Yêu cầu bổ sung chấm công đang chờ xử lý",
  SOURCE_CORRECTED: "Đã hiệu chỉnh lịch", TEMPORARILY_INACTIVE: "Tạm ngừng làm việc", BEFORE_ACTUAL_JOIN: "Chưa đến ngày vào làm",
  ACTUAL_JOIN_UNCONFIRMED: "Chưa xác nhận ngày vào làm", ONBOARDING_CLOSED: "Hồ sơ nhận việc đã đóng",
  AFTER_LAST_WORKING_DATE: "Sau ngày làm việc cuối", SUNDAY_OFF: "Nghỉ Chủ nhật", PATTERN_OFF: "Không có ca theo lịch",
  ASSIGNMENT_MISSING: "Chưa có lịch được gán", ASSIGNMENT_UNRESOLVED: "Chưa xác định được lịch",
  CYCLE_COVERAGE_MISSING: "Lịch chưa được chu kỳ bao phủ", SHIFT_REVISION_MISSING: "Thiếu phiên bản ca hiệu lực",
  SERVICE_NOT_READY: "Dịch vụ tự chấm công chưa được cấu hình hoặc kích hoạt hợp lệ.",
  NO_ACTIVE_DEVICE: "Chưa có thiết bị đang hoạt động.", DEVICE_PROOF_MISSING: "Trình duyệt này chưa có thông tin xác thực thiết bị.",
  DEVICE_NOT_AUTHORIZED: "Thiết bị hoặc thông tin xác thực không hợp lệ.", NETWORK_NOT_ALLOWED: "Kết nối hiện tại không thuộc mạng công ty được phép.",
  NETWORK_AMBIGUOUS: "Cấu hình mạng đang chồng lấn; cần người có thẩm quyền xử lý.",
};
export const label = (value?: string | null) => value ? labels[value] ?? `Cần kiểm tra (${value})` : "Chưa có kết quả";
export const attendanceResult = (presence?: string | null) => label(presence === "INCOMPLETE" ? null : presence);
export const date = (value?: string | null) => value ? value.split("-").reverse().join("/") : "—";
export const time = (value?: string | null) => value ? value.slice(0, 5) : "—";
export const eventTime = (value?: string | null, timezone?: string) => value ? timestamp(value, timezone).slice(-5) : "—";
export function duration(seconds?: number | null) {
  if (seconds == null) return "Chưa có dữ liệu";
  const minutes = Math.floor(seconds / 60);
  return `${Math.floor(minutes / 60)} giờ ${String(minutes % 60).padStart(2, "0")} phút`;
}
export function nextDate(value: string, days = 1) {
  const d = new Date(value + "T00:00:00Z"); d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
}
export function range(from: string, last: string) {
  if (!from || !last || from > last) throw new Error("Ngày kết thúc phải từ ngày bắt đầu trở đi.");
  const to = nextDate(last);
  if (to <= last) throw new Error("Ngày kết thúc ngoài phạm vi hỗ trợ.");
  if ((Date.parse(to) - Date.parse(from)) / 86400000 > 366) throw new Error("Chọn tối đa 366 ngày.");
  return { from, to };
}
export function proposedInstant(workDate: string, clock: string, offset: string) {
  if (parseValue(date(workDate), "date") !== workDate || !parseValue(clock, "time") || !/^(Z|[+-]\d{2}:\d{2})$/.test(offset))
    throw new Error("Ngày, giờ đề nghị hoặc múi giờ chưa hợp lệ.");
  const value = Date.parse(`${workDate}T${clock}:00${offset}`);
  if (!Number.isFinite(value)) throw new Error("Không chuyển được giờ đề nghị theo múi giờ lịch.");
  return new Date(value).toISOString();
}
