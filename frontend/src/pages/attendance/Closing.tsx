import { useState } from "react";
import { Link } from "react-router-dom";
import { Alert,TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { canOpenRoute } from "../../routes/permissions";
import { timestamp } from "../../utils/localDateTime";
import { date,nextDate } from "../my-attendance/format";
import { post,useData } from "../my-attendance/data";
import { Command } from "./Command";
import { BulkPeriod } from "./BulkPeriod";
import { canPublish } from "./periodRules";
import { currentReadiness,periodRoot,type PeriodItem,type Readiness,type ReconciliationProgress } from "./periodData";

const causes:Record<string,string> = {
  NOT_REVIEWING:"Kỳ chưa chuyển sang rà soát",MISSING_REVIEW:"Thiếu bằng chứng rà soát",DOWNSTREAM_LOCKED:"Dữ liệu liên quan đã khóa",
  PERIOD_NOT_ENDED:"Kỳ chưa kết thúc",NO_COVERAGE:"Chưa có lịch thuộc kỳ",OVERTIME_BLOCKED:"Còn vướng dữ liệu tăng ca",
  OPEN_ISSUES:"Còn ngoại lệ chặn chốt công",UNRESOLVED_MEMBERSHIP:"Chưa xác định đủ nhân viên thuộc kỳ",
  NOT_CALCULATED:"Chưa tính công",STALE:"Nguồn công đã thay đổi",CYCLE_NOT_COVERED:"Ngày chưa được chu kỳ bao phủ",
  LOCKED_SOURCE:"Nguồn ngày công đã khóa",LEAVE_ATTENDANCE_CONFLICT:"Xung đột giữa nghỉ và chấm công",
  AMBIGUOUS_SOURCE:"Có nhiều nguồn công hiện hành",
};
const issueGroups = {
  INCOMPLETE:"Ca thiếu lượt chưa xử lý",
  PENDING_MISSING_ATTENDANCE:"Đơn bổ sung chấm công đang chờ",
  LEAVE_ATTENDANCE_CONFLICT:"Xung đột nghỉ và chấm công",
  UNMATCHED:"Lượt chưa ghép ca",
  UNSCHEDULED_ATTENDANCE:"Chấm công ngoài lịch",
  ATTENDANCE_CYCLE_CONFIGURATION_ISSUE:"Cấu hình chu kỳ cần xử lý",
  PENDING_CORRECTION:"Hiệu chỉnh công đang chờ",
  ATTENDANCE_CALCULATION_PENDING:"Tính công đang chờ nguồn",
};
const eventNames:Record<string,string> = {
  ATTENDANCE_PERIOD_CREATED:"Tạo kỳ",
  ATTENDANCE_PERIOD_REVIEW_STARTED:"Bắt đầu rà soát",
  ATTENDANCE_PERIOD_RECONCILIATION_QUEUED:"Xếp lịch tính lại",
};
type PeriodAudit = {events:{action:string;actorId:number;occurredAt:string;reason:string;periodVersionId:number|null}[]};
const explain = (code:string) => causes[code] ?? code;

export function Closing({item,businessDate,timezone,startReview,done,revision,reload,requestKey,setRequestKey}:{
  item:PeriodItem;businessDate:string;timezone:string;startReview:boolean;done:(text:string)=>void;revision:number;
  reload:()=>void;requestKey?:string;setRequestKey:(key:string)=>void;
}) {
  const {account} = useAuth();
  const p = item.period;
  const [action,select] = useState<"review"|"finalize"|"reconcile"|undefined>(startReview && item.canReview ? "review" : undefined);
  const [details,show] = useState(false);
  const root = periodRoot + "/" + p.id;
  const readiness = useData<Readiness>(root+"/finalization-readiness",revision);
  const live = currentReadiness(p,readiness.data);
  const progress = useData<ReconciliationProgress|null>(root+"/reconciliation-progress" +
    (requestKey ? "?"+new URLSearchParams({requestKey}) : ""),revision);
  const audit = useData<PeriodAudit>(root+"/history",revision);
  const canReconcile = item.canReconcile && p.startDate <= businessDate;
  const canFinalize = !!live && item.canFinalize && canPublish(p,live);
  const canOpenAttendance = canOpenRoute(account?.grants,"attendance");
  const canOpenOvertime = canOpenRoute(account?.grants,"overtime");
  const eventList = (audit.data?.events ?? []).filter(e => eventNames[e.action]).slice(-8).reverse();
  return <>
    <section className="panel" aria-label="Điều kiện chốt công">
      <h3>Điều kiện chốt công</h3>
      {readiness.state}
      {readiness.data && !live && <Alert>Kỳ vừa thay đổi. Tải lại để kiểm tra điều kiện của phiên hiện hành.</Alert>}
      {live && <>
        <Alert type={live.ready ? "success" : "warning"}>
          {live.ready ? "Đủ điều kiện chốt" : "Chưa đủ điều kiện chốt"} · {live.employeeCount} nhân viên · {timestamp(live.observedAt,timezone)}
        </Alert>
        {live.reasons.length > 0 && <ul className="ws-period-evidence">{live.reasons.map(code => <li key={code}>{explain(code)}</li>)}</ul>}
        <TableScroll label="Nhóm ngoại lệ chặn chốt">
          <table className="ws-period-check-table">
            <thead><tr><th scope="col">Nhóm vấn đề</th><th scope="col">Kết quả</th><th scope="col">Nguồn</th></tr></thead>
            <tbody>
              {Object.entries(issueGroups).map(([code,name]) => {
                const count = live.blockingIssuesByCode[code] ?? 0;
                return <tr key={code}><td>{name}</td><td>{count ? `${count} ngoại lệ` : "Không có ngoại lệ mở"}</td>
                  <td>{count > 0 && canOpenAttendance ? <Link to="/attendance">Xem chấm công</Link> : "—"}</td></tr>;
              })}
              <tr><td>Xác nhận và kết quả xử lý tăng ca</td>
                <td>{live.reasons.includes("OVERTIME_BLOCKED") ? "Còn vướng" : "Không có trở ngại"}</td>
                <td>{live.reasons.includes("OVERTIME_BLOCKED") && canOpenOvertime ? <Link to="/overtime">Xem tăng ca</Link> : "—"}</td></tr>
            </tbody>
          </table>
        </TableScroll>
        {live.blockedEmployees.length > 0 && <>
          <div><button className="button button-secondary" aria-expanded={details} onClick={() => show(value => !value)}>
            {details ? "Ẩn ngày cần xử lý" : "Xem ngày cần xử lý"} · {live.blockedEmployees.length} nhân viên
          </button></div>
          {details && <div className="ws-period-evidence">{live.blockedEmployees.map(employee => <details key={employee.employeeId}>
            <summary>Nhân viên #{employee.employeeId} · {employee.days.length} ngày</summary>
            <ul>{employee.days.map(day => <li key={day.workDate}>{date(day.workDate)} · {day.reasons.map(explain).join(", ")}
              {day.issueIds.length > 0 && " · Ngoại lệ #" + day.issueIds.join(", #")}</li>)}</ul>
          </details>)}</div>}
        </>}
      </>}
    </section>
    <div className="ws-tools">
      <button className="button button-secondary" onClick={reload}>Kiểm tra lại điều kiện chốt</button>
      {item.canReview && <button className="button button-primary" onClick={() => select("review")}>Bắt đầu rà soát</button>}
      {canReconcile && <button className="button button-secondary" onClick={() => select("reconcile")}>Tính lại hàng loạt</button>}
      {canFinalize && <button className="button button-primary" onClick={() => select("finalize")}>
        {p.currentFinalizedVersionNo ? "Chốt lại kỳ" : "Chốt kỳ"}
      </button>}
    </div>
    <section className="panel" aria-label="Tiến độ tính lại">
      <h3>Tiến độ tính lại</h3>
      {progress.state}
      {!progress.state && !progress.data && <p>Chưa có yêu cầu tính lại cho kỳ.</p>}
      {progress.data && <div className="ws-period-evidence">
        <p>{date(progress.data.from)} – {date(nextDate(progress.data.to,-1))} · {progress.data.employeeCount} nhân viên · Xếp hàng lúc {timestamp(progress.data.queuedAt,timezone)}</p>
        <p>Trạng thái hiện tại của {progress.data.taskCount} tác vụ</p>
        <dl className="ws-period-facts">
          <div><dt>Đã tính</dt><dd>{progress.data.done}</dd></div>
          <div><dt>Trong hàng đợi / Đang chạy</dt><dd>{progress.data.ready} / {progress.data.running}</dd></div>
          <div><dt>Chờ xử lý lại</dt><dd>{progress.data.waiting}</dd></div>
        </dl>
      </div>}
    </section>
    <section className="panel" aria-label="Lịch sử xử lý kỳ">
      <h3>Lịch sử xử lý kỳ</h3>
      {audit.state}
      {audit.data && (eventList.length ? <ol className="am-log-history">{eventList.map((event,index) => <li key={event.occurredAt+index}>
        <strong>{eventNames[event.action]}</strong>
        <p>{timestamp(event.occurredAt,timezone)} · Tài khoản #{event.actorId}
          {event.periodVersionId && " · Bản ghi phiên #"+event.periodVersionId}</p>
        <p>{event.reason}</p>
      </li>)}</ol> : <p>Chưa có sự kiện rà soát hoặc tính lại.</p>)}
    </section>
    {action === "review" && item.canReview && <Command title={"Bắt đầu rà soát kỳ #"+p.id} containerClassName="am-manual-dialog"
      close={() => select(undefined)} done={done} submit={async (_,__,reason) => {
        const receipt = await post<{reviewVersionNo:number}>(root+"/review",{reason,expectedVersion:p.version});
        return `Kỳ #${p.id} đang rà soát phiên ${receipt.reviewVersionNo}.`;
      }}><p>{date(p.startDate)} – {date(p.endDate)} · Tạo phiên rà soát mới cho toàn kỳ.</p></Command>}
    {action === "reconcile" && canReconcile && <BulkPeriod period={p} cycle={item.cycle.code} businessDate={businessDate}
      close={() => select(undefined)} reload={reload} saved={(receipt,key) => {
        setRequestKey(key);
        select(undefined);
        done(`Đã xếp hàng ${receipt.taskCount} tác vụ cho ${receipt.employeeCount} nhân viên.`);
      }} />}
    {action === "finalize" && canFinalize && <Command title={"Chốt kỳ #"+p.id} close={() => select(undefined)} done={done}
      submit={async (_,__,reason) => {
        const result = await post<{currentFinalizedVersionNo:number;employeeCount:number}>(root+"/finalize",{reason,expectedVersion:p.version});
        return `Đã chốt kỳ #${p.id} · Phiên ${result.currentFinalizedVersionNo} · ${result.employeeCount} nhân viên.`;
      }}>
      <p>{date(p.startDate)} – {date(p.endDate)} · Ghi chính thức phiên {(p.currentFinalizedVersionNo ?? 0)+1}.</p>
    </Command>}
  </>;
}
