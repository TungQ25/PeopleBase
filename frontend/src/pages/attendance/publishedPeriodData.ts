import type { Page } from "./attendanceDayData";
import type { Period } from "./periodRules";

export type PeriodRevision = {
  periodVersionId:number;versionNo:number;sealed:boolean;reviewedById:number|null;reviewedAt:string|null;
  finalizedById:number|null;finalizedAt:string|null;
};
export type PeriodEvent = {
  action:string;actorId:number;occurredAt:string;reason:string;periodVersionId:number|null;
  previousState:string|null;state:string|null;previousVersion:string|null;version:string|null;
};
export type History = {
  period:Period;versions:PeriodRevision[];events:PeriodEvent[];
  reopens:{versionNo:number;reopenedById:number;reopenedAt:string;reason:string}[];
};
export type PublishedSummary = {employeeCount:number;employeeDayCount:number|null;resultCount:number};
export type PublishedResult = {
  employeeId:number;employeeCode:string;employeeName:string;workDate:string;slot:string;
  outcome:{requirement:string;completion:string;presence:string;coveringReason:string|null;checkIn:string|null;checkOut:string|null;
    workingSeconds:number|null;lateSeconds:number;earlyLeaveSeconds:number;late:boolean;early:boolean;timezone:string};
  source:{type:"BASE"|"CORRECTED"|"LEGACY";runId:number|null;correctionId:number|null;scheduleId:number;revisionId:number;
    scheduledShiftId:number|null;resultId:number};
};
export type PublishedResults = {periodId:number;version:PeriodRevision;summary:PublishedSummary;results:Page<PublishedResult>};
type Change = "ADDED"|"REMOVED"|"RESULT_CHANGED"|"SOURCE_CHANGED";
export type PublicationComparison = {
  periodId:number;before:PeriodRevision;after:PeriodRevision;beforeSummary:PublishedSummary;afterSummary:PublishedSummary;
  added:number;removed:number;resultChanged:number;sourceOnly:number;affectedEmployees:number;changedSourceDays:number;
  changes:Page<{employeeId:number;employeeCode:string;employeeName:string;workDate:string;slot:string;change:Change;
    before:PublishedResult|null;after:PublishedResult|null}>;
};
export const publicationChanges:Record<Change,string> = {
  ADDED:"Thêm ca",REMOVED:"Bỏ ca",RESULT_CHANGED:"Đổi kết quả",SOURCE_CHANGED:"Đổi tham chiếu nguồn",
};
export const periodEventNames:Record<string,string> = {
  ATTENDANCE_PERIOD_CREATED:"Tạo kỳ",
  ATTENDANCE_PERIOD_REVIEW_STARTED:"Bắt đầu rà soát",
  ATTENDANCE_PERIOD_FINALIZED:"Chốt kỳ",
  ATTENDANCE_PERIOD_REOPENED:"Mở lại kỳ",
  ATTENDANCE_PERIOD_RECONCILIATION_QUEUED:"Xếp hàng tính lại",
};

export function latestPublications(versions:PeriodRevision[]) {
  return versions.filter(version => version.sealed).sort((a,b) => b.versionNo-a.versionNo);
}

export function validPublicationPair(from:number,to:number,versions:PeriodRevision[]) {
  return from<to && versions.some(version => version.sealed && version.versionNo===from)
    && versions.some(version => version.sealed && version.versionNo===to);
}

export function publicationTime(value:string|null,timezone:string) {
  return value ? new Intl.DateTimeFormat("en-GB",{timeZone:timezone,hour:"2-digit",minute:"2-digit",
    second:"2-digit",hourCycle:"h23"}).format(new Date(value)) : "—";
}
