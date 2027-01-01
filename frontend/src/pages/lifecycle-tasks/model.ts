import type { CaseKind, TaskAction, TaskState } from "../../api/lifecycleTasks";

export const taskStates: Record<TaskState, string> = {
  TODO: "Chưa bắt đầu", IN_PROGRESS: "Đang thực hiện", DONE: "Chờ xác minh",
  VERIFIED: "Đã xác minh", WAIVED: "Đã miễn", CANCELLED: "Đã hủy",
};
export const caseKinds: Record<CaseKind, string> = { ONBOARDING: "Tiếp nhận", OFFBOARDING: "Bàn giao" };
export const taskActions: Record<TaskAction, string> = {
  start: "Bắt đầu", progress: "Cập nhật tiến độ", complete: "Hoàn thành", verify: "Xác minh",
  waive: "Miễn nhiệm vụ", cancel: "Hủy nhiệm vụ", assign: "Giao lại", edit: "Chỉnh sửa",
};
export const eventNames: Record<string, string> = {
  CREATED: "Tạo nhiệm vụ", EDITED: "Chỉnh sửa nhiệm vụ", ASSIGNED: "Giao lại nhiệm vụ", STARTED: "Bắt đầu",
  PROGRESS: "Cập nhật tiến độ", COMPLETED: "Ghi nhận hoàn thành", VERIFIED: "Xác minh kết quả",
  WAIVED: "Miễn nhiệm vụ", CANCELLED: "Hủy nhiệm vụ",
};
export function lifecycleSource(requested: string | null, personal: boolean, work: boolean, lifecycle: boolean) {
  const available = [personal && "personnel", work && "work", lifecycle && "lifecycle"].filter(Boolean);
  return available.includes(requested ?? "personnel") ? (requested ?? "personnel") : available[0];
}
export function isTaskId(value: string | null): value is string {
  return !!value && /^[1-9]\d*$/.test(value) && BigInt(value) <= 9223372036854775807n;
}
