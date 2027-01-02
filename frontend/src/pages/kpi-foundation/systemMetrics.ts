// Explicit V1.1 configuration only; never infer a binding from a name or unit.
export const observationRule = "ASSIGNMENT_REVISION_WITHIN_CYCLE";
export const systemMetrics = [
  {code:"ATTENDED_DAYS",label:"Ngày có mặt hợp lệ",source:"ATTENDANCE",unit:"DAYS",grain:"Ngày nghiệp vụ",aggregate:"Đếm ngày phân biệt"},
  {code:"LATE_COUNT",label:"Số lần đi muộn",source:"ATTENDANCE",unit:"COUNT",grain:"Lần chấm công",aggregate:"Đếm lần"},
  {code:"LATE_MINUTES",label:"Phút đi muộn",source:"ATTENDANCE",unit:"MINUTES",grain:"Lần chấm công",aggregate:"Cộng lượng nguồn"},
  {code:"EARLY_LEAVE_COUNT",label:"Số lần về sớm",source:"ATTENDANCE",unit:"COUNT",grain:"Lần chấm công",aggregate:"Đếm lần"},
  {code:"EARLY_LEAVE_MINUTES",label:"Phút về sớm",source:"ATTENDANCE",unit:"MINUTES",grain:"Lần chấm công",aggregate:"Cộng lượng nguồn"},
  {code:"WORKED_MINUTES",label:"Phút làm việc thực tế",source:"ATTENDANCE",unit:"MINUTES",grain:"Lần chấm công",aggregate:"Cộng lượng nguồn"},
  {code:"APPROVED_LEAVE_DAYS",label:"Ngày nghỉ phép được duyệt có hiệu lực",source:"LEAVE",unit:"DAYS",grain:"Ngày / buổi nghỉ",aggregate:"Cộng lượng nguồn"},
  {code:"CONFIRMED_OT_MINUTES",label:"Phút OT thực tế đã xác nhận",source:"OVERTIME",unit:"MINUTES",grain:"Xác nhận OT",aggregate:"Cộng lượng nguồn"},
] as const;
export function metricState(status?:string){return status==="SUPPORTED"?"Đã cấu hình; cần capture nguồn đủ điều kiện":status==="UNSUPPORTED"?"Chưa hỗ trợ phương pháp chấm này":status==="UNAVAILABLE"?"Nguồn chưa đủ chứng cứ":status==="AVAILABLE"?"Có chứng cứ nguồn":"Chưa cấu hình metric cho revision này";}
