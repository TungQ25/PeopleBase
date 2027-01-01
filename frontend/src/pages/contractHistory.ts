import type { ContractEvent } from "../api/contracts.ts";

export const eventLabels: Record<string, string> = {
  CREATE: "Tạo bản nháp", RENEW: "Tạo nháp gia hạn", UPDATE_DRAFT: "Sửa bản nháp",
  FINALIZE: "Chốt hợp đồng", RETURN_TO_DRAFT: "Trả về bản nháp", ACTIVATE: "Kích hoạt",
  EXPIRE: "Hết hạn", TERMINATE: "Chấm dứt", CANCEL: "Hủy hợp đồng",
  UPLOAD_FILE: "Ghi nhận tải tệp", REPLACE_FILE: "Ghi nhận thay tệp", UNKNOWN: "Sự kiện chưa nhận diện",
};
export const evidenceLabels: Record<string, string> = {
  MISSING_ORIGIN: "Chưa có đủ chứng cứ về sự kiện khởi tạo hợp đồng.",
  ACTOR_UNAVAILABLE: "Thiếu chứng cứ định danh người thực hiện.",
  UNKNOWN_EVENT: "Loại sự kiện chưa được nhận diện.", CLOCK_ORDER: "Thời điểm ghi nhận không theo thứ tự sự kiện.",
  SNAPSHOT_GAP: "Dữ liệu trước sự kiện chưa khớp bản ghi liền trước.",
  SNAPSHOT_UNAVAILABLE: "Dữ liệu trước hoặc sau sự kiện thiếu hoặc không hợp lệ.",
  MISSING_REASON: "Chưa có lý do được ghi nhận cho thao tác này.",
  INVALID_REASON: "Không xác minh được lý do gắn với sự kiện.",
  INVALID_TRANSITION: "Trạng thái trước và sau chưa khớp loại sự kiện.",
  DOCUMENT_DETAILS_WITHHELD: "Chi tiết tài liệu chưa được mở trong phạm vi này.",
};

export function eventTime(value: string) {
  return new Intl.DateTimeFormat("vi-VN", { timeZone: "UTC", year: "numeric", month: "2-digit",
    day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit", hourCycle: "h23" }).format(new Date(value));
}

export function changedTerms(event: ContractEvent) {
  const keys = ["code", "type", "status", "signedDate", "startDate", "endDate", "terminationDate"] as const;
  return keys.filter(key => (event.before?.[key] ?? null) !== (event.after?.[key] ?? null));
}
