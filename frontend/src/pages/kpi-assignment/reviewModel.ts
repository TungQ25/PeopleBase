export const reviewLabels:Record<string,string>={DRAFT:"Bản nháp",UNDER_MANAGER_REVIEW:"Quản lý đang đánh giá",PENDING_APPROVAL:"Chờ HR duyệt",RETURNED_FOR_REVISION:"Trả lại để sửa",APPROVED:"Đã duyệt",LOCKED:"Đã khóa",SUPERSEDED:"Đã có bản thay thế",CANCELLED:"Đã hủy",NARRATIVE:"Nhận xét đánh giá",START:"Bắt đầu đánh giá",VERIFY:"Xác minh và chấm KPI",OVERRIDE:"Điều chỉnh điểm",SUBMIT:"Gửi HR duyệt",APPROVE:"Phê duyệt",RETURN_FOR_REVISION:"Trả lại để sửa",LOCK:"Khóa đánh giá",CORRECT:"Tạo bản sửa",REROUTE:"Chuyển reviewer",CANCEL:"Hủy đánh giá"};
export function reviewActionBody(version:string,action:string,reason:string,key:string,reviewer?:string){
  if(["RETURN_FOR_REVISION","CORRECT","REROUTE","CANCEL"].includes(action)&&!reason.trim())throw new Error("Cần lý do thao tác.");
  if((action==="REROUTE"||action==="CORRECT"&&reviewer)&&(!reviewer||!(/^[1-9]\d*$/).test(reviewer)))throw new Error("Cần chọn reviewer mới.");
  return {version,action,reason:reason.trim()||null,idempotencyKey:key,...(action==="REROUTE"||action==="CORRECT"&&reviewer)?{reviewerId:Number(reviewer)}:{}};
}
