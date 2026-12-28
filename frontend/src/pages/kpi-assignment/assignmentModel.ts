/** Decimal strings stay exact across form, JSON and PostgreSQL NUMERIC. */
export function positiveDecimal(value:string){return /^\d+(\.\d+)?$/.test(value) && /[1-9]/.test(value);}
export function nonnegativeDecimal(value:string){return /^\d+(\.\d+)?$/.test(value);}
export function weightValid(value:string){
  if(!positiveDecimal(value))return false;
  const [whole,fraction=""]=value.replace(/^0+(?=\d)/,"").split(".");
  return whole.length<3 || whole==="100" && !/[1-9]/.test(fraction);
}
export function observedInstant(local:string){
  if(!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2})?$/.test(local))throw new Error("Ngày ghi nhận không hợp lệ.");
  return new Date(local+"+07:00").toISOString();
}
export const assignmentLabels:Record<string,string>={DRAFT:"Bản nháp",ACTIVE:"Đang giao",EXEMPT:"Miễn theo ngoại lệ",CANCELLED:"Đã hủy",CREATE:"Tạo bản nháp",REVISE:"Tạo revision",ACTIVATE:"Kích hoạt",CANCEL:"Hủy giao KPI"};
const cancelReasons:Record<string,string>={STATE:"Chỉ hủy KPI ở trạng thái Bản nháp hoặc Đang giao.",PROGRESS:"KPI đã có tiến độ, không thể hủy.",EVIDENCE:"KPI đã có minh chứng, không thể hủy.",REVIEW:"Đã có dữ liệu đánh giá trong kỳ, không thể hủy."};
export function cancelAction(source:{canAssign:boolean;status:string;canCancel?:boolean;cancellationBlockers?:readonly string[]}){
  const visible=source.canAssign&&["DRAFT","ACTIVE"].includes(source.status);
  return {visible,enabled:visible&&source.canCancel===true,reasons:(source.cancellationBlockers?.length?source.cancellationBlockers.map(code=>cancelReasons[code]??"Có phụ thuộc chưa được xác minh; hãy tải lại dữ liệu."):["Chưa xác minh đủ điều kiện hủy; hãy tải lại dữ liệu."])};
}
