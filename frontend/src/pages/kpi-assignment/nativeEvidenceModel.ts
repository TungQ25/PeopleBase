import type {SystemCapture} from "../../api/kpiReviews";

export function nativeAssessmentBody(version:string,assignment:{assignment_id:number;revision_no:number},capture:SystemCapture|undefined,reason:string,key:string){
  if(!capture||capture.status!=="AVAILABLE"||!Number.isSafeInteger(capture.evidenceId)||capture.evidenceId<=0)throw new Error("Cần lấy minh chứng hệ thống đủ điều kiện trước khi xác minh.");
  if(!version||!reason.trim()||!key)throw new Error("Cần phiên bản nguồn, căn cứ và mã yêu cầu.");
  return {version,assignmentId:assignment.assignment_id,assignmentRevision:assignment.revision_no,evidenceId:capture.evidenceId,reason:reason.trim(),idempotencyKey:key};
}
