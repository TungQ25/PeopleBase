// ApiError.error is an HTTP reason, not a domain code. These are literal
// translations only. Never use message text to select an action or infer state.
const messages = new Map(Object.entries({
  "This record has changed. Reload it before saving again.": "Bản ghi đã thay đổi. Hãy tải lại trước khi lưu.",
  "A current revision is required. Reload the record before saving.": "Cần phiên bản hiện tại. Hãy tải lại bản ghi trước khi lưu.",
  "Send the current revision as a quoted If-Match header.": "Phiên bản gửi lên không hợp lệ. Hãy tải lại bản ghi.",
  "Team code already exists in this department.": "Mã nhóm đã tồn tại trong phòng ban này.",
  "Team code is immutable.": "Không thể thay đổi mã nhóm.",
  "Team department is immutable.": "Không thể chuyển nhóm sang phòng ban khác.",
  "Team does not belong to this department.": "Nhóm không thuộc phòng ban này.",
  "The parent department must be active.": "Phòng ban phải đang hoạt động.",
  "Department not found.": "Không tìm thấy phòng ban.",
  "Organization record not found in this unit.": "Không tìm thấy bản ghi trong đơn vị này.",
  "The record is already inactive. Reactivation is unavailable.": "Bản ghi đã ngừng hoạt động và không thể kích hoạt lại.",
  "Deactivation is blocked by active teams or current/future assignments. No records were changed.": "Chưa thể ngừng hoạt động vì còn nhóm đang hoạt động hoặc phân công hiện tại hay tương lai. Dữ liệu chưa thay đổi.",
  "Confirm the deactivation.": "Vui lòng xác nhận ngừng hoạt động.",
  "Confirmation is required.": "Vui lòng xác nhận.",
  "Enter a reason.": "Vui lòng nhập lý do.",
  "Code cannot be changed.": "Không thể thay đổi mã.",
  "Department cannot be changed.": "Không thể thay đổi phòng ban.",
  "Refresh the profile before changing Personal Email.": "Hãy tải lại hồ sơ trước khi thay đổi email cá nhân.",
  "Personal Email is read-only in this profile.": "Email cá nhân chỉ được xem trong hồ sơ này.",
  "Current password is incorrect.": "Mật khẩu hiện tại không đúng.",
  "Too many requests. Try again later.": "Bạn đã gửi quá nhiều yêu cầu.",
  "Use the deactivation command with reason, confirmation and current revision. Reactivation is unavailable.": "Hãy dùng thao tác ngừng hoạt động với lý do, xác nhận và phiên bản hiện tại. Không thể kích hoạt lại.",
  "Authentication is temporarily unavailable. Try again later.": "Tạm thời không thể xác thực. Vui lòng thử lại sau.",
  "must not be blank": "Không được để trống.",
  "must not be empty": "Không được để trống.",
  "must not be null": "Vui lòng nhập thông tin này.",
  "must be true": "Vui lòng xác nhận.",
  "must be greater than 0": "Giá trị phải lớn hơn 0.",
  "must be greater than or equal to 0": "Giá trị không được âm.",
  "must be a well-formed email address": "Địa chỉ email không hợp lệ.",
  "must be a past date": "Ngày phải trước hôm nay.",
}));

export function translatedDetail(detail: string) {
  const size = /^size must be between (\d+) and (\d+)$/.exec(detail);
  if (size) return `Độ dài phải từ ${size[1]} đến ${size[2]} ký tự.`;
  return messages.get(detail) ?? detail;
}

export function fieldMessages(fields: Record<string, string>) {
  return Object.fromEntries(Object.entries(fields).map(([key, value]) => [key, translatedDetail(value)]));
}
