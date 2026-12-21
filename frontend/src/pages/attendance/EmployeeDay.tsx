import { useLayoutEffect, useRef, useState } from "react";
import { Alert, EmptyState, PageHeader, Pagination, TableScroll } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { attendanceResult, date, duration, eventTime, label, nextDate, time } from "../my-attendance/format";
import { useData } from "../my-attendance/data";
import { employeePath, managementDayPath, periodText, type Log, type LogHistory, type LogVersion, type ManagementDay, type Page, type WorkSelection } from "./attendanceDayData";
import { ManualLogDialog } from "./Manual";
import { IssueReview } from "./IssueReview";
import { reviewPath, type ReviewContext } from "./exceptionData";
import { reviewAllowed } from "./rules";

export function EmployeeDay({selection, revision, saved, back, refresh}: {
  selection: WorkSelection; revision: number; saved: (text:string) => void; back: () => void; refresh: () => void;
}) {
  const {day, employee} = selection;
  const base = employeePath(employee.id);
  const context = useData<ManagementDay>(managementDayPath(employee.id,day),revision);
  const [logPage, turn] = useState(0);
  const [historyId, openHistory] = useState<number>();
  const [action, command] = useState<{mode:"create" | "edit" | "void";log?:Log}>();
  const [accept, openAcceptance] = useState(false);
  const [notice, setNotice] = useState("");
  const heading = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    heading.current?.focus();
  }, []);
  const query = new URLSearchParams({from:day,to:nextDate(day),size:"10",page:String(logPage)});
  const results = useData<{logs:Page<Log>}>(context.data ? base + "/logs?" + query : null,revision);
  const data = context.data;
  const issueId = selection.slot && data?.incompleteIssues?.[selection.slot];
  const review = useData<ReviewContext>(issueId ? reviewPath(employee.id,issueId,day) : null,revision);
  const acceptance = review.data?.options.find(option => option.action === "ACCEPT_AS_INCOMPLETE");
  const historyPanel = useRef<HTMLHeadingElement>(null);
  function showHistory(id:number) {
    openHistory(id);
    requestAnimationFrame(() => historyPanel.current?.focus());
  }

  return (
    <>
      <div ref={heading} tabIndex={-1}>
        <PageHeader title="Chi tiết chấm công" description={`${employee.name} · ${employee.code} · ${date(day)}${selection.slot ? " · " + label(selection.slot) : ""}`}
          action={<button className="button button-secondary" onClick={back}>Quay lại chấm công</button>} />
      </div>
      {notice && <Alert type="success" onClose={() => setNotice("")}>{notice}</Alert>}
      {context.state}
      {data && (
        <>
          <section className="panel am-evidence">
            <h2>Lịch làm việc và kết quả</h2>
            <ResultFacts data={data} slot={selection.slot} />
          </section>
          <section className="panel am-evidence" aria-label="Log chấm công gốc">
            <h2>Log chấm công gốc</h2>
            {results.state}
            {results.data && (results.data.logs.items.length ? (
              <>
                <TableScroll label="Dữ liệu chấm công trong ngày">
                  <table className="am-evidence-table">
                    <thead><tr>{["Sự kiện","Giờ lượt hiện hành","Nguồn","Khớp ca","Trạng thái","Thao tác"].map(column => <th scope="col" key={column}>{column}</th>)}</tr></thead>
                    <tbody>{results.data.logs.items.map(log => {
                      const match = data.calculation?.matches.find(item => item.logId === log.logId && item.logRevisionId === log.effective.revisionId);
                      const chosen = data.calculation?.results.some(result => result.inLogId === log.logId || result.outLogId === log.logId);
                      const editable = log.source === "MANUAL" && !log.effective.voided && !log.missingRequestId && log.status === "ACTIVE";
                      const status = log.status !== "ACTIVE" ? label(log.status)
                        : match?.status === "MATCHED" && chosen ? "Hiệu lực trong kết quả" : "Đã ghi";
                      return (
                        <tr key={log.logId}>
                          <td>{label(log.eventType)} <small>#{log.logId}</small></td>
                          <td className="am-shift-time">{eventTime(log.effective.eventAt,log.effective.timezone)}</td>
                          <td>{label(log.source)}</td>
                          <td>{log.status !== "ACTIVE" ? "—"
                            : match ? label(match.status) + (match.slot ? " · " + label(match.slot) : "") : "Chưa có kết quả khớp"}</td>
                          <td>{status}</td>
                          <td><div className="am-navigation">
                            <button className="text-button" onClick={() => showHistory(log.logId)}>Lịch sử</button>
                            {editable && data.canEdit && <button className="text-button" onClick={() => command({mode:"edit",log})}>Sửa lượt</button>}
                            {editable && data.canVoid && <button className="text-button" onClick={() => command({mode:"void",log})}>Hủy lượt</button>}
                          </div></td>
                        </tr>
                      );
                    })}</tbody>
                  </table>
                </TableScroll>
                <PageNav page={results.data.logs} change={turn} title="Phân trang lượt chấm công" />
              </>
            ) : <EmptyState title="Chưa có lượt chấm công trong ngày" description="Các lượt đã lưu của nhân viên sẽ xuất hiện tại đây." />)}
            <small>Giờ gốc và các phiên hiệu chỉnh được lưu trong lịch sử từng lượt. Lượt tự chấm công và lượt đã hủy chỉ đọc.</small>
          </section>
          {(data.canCreate || reviewAllowed(review.data?.options,"ACCEPT_AS_INCOMPLETE")) && <div className="am-navigation">
            {data.canCreate && <button className="button button-secondary" onClick={() => command({mode:"create"})}>Nhập thủ công</button>}
            {reviewAllowed(review.data?.options,"ACCEPT_AS_INCOMPLETE") &&
              <button className="button button-secondary" onClick={() => openAcceptance(true)}>Chấp nhận thiếu lượt</button>}
          </div>}
          {acceptance && !acceptance.allowed && <p className="am-coverage">{acceptance.blocker}</p>}
          <section className="panel am-evidence" aria-label="Lịch sử xử lý chấm công">
            <h2 ref={historyPanel} tabIndex={-1}>Lịch sử xử lý</h2>
            {historyId ? <History key={historyId} id={historyId} base={base} revision={revision} close={() => openHistory(undefined)} />
              : <p>Chọn lịch sử của một lượt để xem giờ gốc, người thực hiện và các phiên hiệu chỉnh.</p>}
            <details>
              <summary>Phiên tính công</summary>
              {data.calculation ? <p>
                #{data.calculation.id} · {data.calculation.sourceType === "CORRECTED" ? "Hiệu chỉnh" : "Gốc"} · phiên {data.calculation.revisionNo}
                {" · "}{timestamp(data.calculation.calculatedAt,data.calculation.timezone)} · Tài khoản #{data.calculation.actorId}
                <br />{data.calculation.reason}
              </p> : <p>Chưa có phiên tính cho kết quả đang xem.</p>}
            </details>
          </section>
        </>
      )}
      {action && data && (
        <ManualLogDialog selection={selection} businessDate={data.businessDate} mode={action.mode} log={action.log}
          close={() => command(undefined)} refresh={() => {command(undefined);refresh();}}
          saved={text => {
            if (action.log) openHistory(action.log.logId);
            command(undefined);
            setNotice(text);
            saved(text);
          }} />
      )}
      {accept && issueId && <IssueReview id={issueId} employee={employee.id} name={employee.name} day={day} accept
        close={() => openAcceptance(false)} saved={text => {openAcceptance(false);setNotice(text);saved(text);}} />}
    </>
  );
}

function minutes(seconds:number, violation:boolean) {
  return Math.floor(seconds / 60) + " phút" + (violation ? " · Vi phạm" : "");
}

function ResultFacts({data,slot}: {data:ManagementDay;slot?:string}) {
  const planned = data.shifts.find(shift => shift.slot === slot);
  const result = data.calculation?.results.find(shift => shift.slot === slot);
  const timezone = data.calculation?.timezone ?? data.timezone;
  const missing = result?.completion === "INCOMPLETE" ? (!result.effectiveCheckIn ? "Thiếu giờ vào" : "Thiếu giờ ra") : null;
  const status = data.resultStatus === "FINALIZED_UNAVAILABLE" ? "Chưa có kết quả từ phiên chốt"
    : data.resultStatus === "FINALIZED" ? `Bản chốt phiên ${data.period?.finalizedVersion ?? "—"}`
    : label(data.resultStatus);
  return (
    <>
      <dl className="am-evidence-facts">
        <div><dt>Lịch làm việc</dt><dd>{data.scheduleName ?? "Chưa xác định"}</dd></div>
        <div><dt>Ca theo lịch</dt><dd>{planned?.start && planned.end ? `${time(planned.start)}–${time(planned.end)}` : "—"}</dd></div>
        <div><dt>Kỳ công</dt><dd>{periodText(data)}</dd></div>
        <div><dt>Giờ vào hiệu lực</dt><dd>{eventTime(result?.effectiveCheckIn,timezone)}</dd></div>
        <div><dt>Giờ ra hiệu lực</dt><dd>{eventTime(result?.effectiveCheckOut,timezone)}</dd></div>
        <div><dt>Thời lượng làm việc</dt><dd>{duration(result?.completion === "INCOMPLETE" ? null : result?.normalWorkingSeconds)}</dd></div>
        <div><dt>Mức đủ lượt</dt><dd>{result ? label(result.completion) : "Chưa có kết quả"}</dd></div>
        <div><dt>Kết quả chấm công</dt><dd>{attendanceResult(result?.presence)}</dd></div>
        <div><dt>Ngoại lệ của ca</dt><dd>{missing ?? "—"}</dd></div>
        <div><dt>Đi muộn</dt><dd>{result?.effectiveCheckIn ? minutes(result.lateSeconds,result.lateViolation) : "—"}</dd></div>
        <div><dt>Về sớm</dt><dd>{result?.effectiveCheckOut ? minutes(result.earlyLeaveSeconds,result.earlyLeaveViolation) : "—"}</dd></div>
        <div><dt>Dung sai theo ca</dt><dd>{planned?.lateGrace != null && planned.earlyGrace != null
          ? `Muộn ${planned.lateGrace} phút · Sớm ${planned.earlyGrace} phút` : "—"}</dd></div>
        <div><dt>Nguồn kết quả</dt><dd>{status}</dd></div>
      </dl>
      {data.openBlockingIssues.length > 0 && <Alert type="warning">Ngoại lệ chặn trong ngày · {
        [...new Set(data.openBlockingIssues.map(issue => label(issue.code)))].join(" · ")
      }</Alert>}
    </>
  );
}

function History({id,base,revision,close}: {id:number;base:string;revision:number;close:()=>void}) {
  const [page, turn] = useState(0);
  const detail = useData<LogHistory>(base + "/logs/" + id + "?size=6&page=" + page,revision);
  const data = detail.data;
  return <>
    <div className="am-navigation">
      <h3>Lượt #{id}</h3>
      <button className="text-button" onClick={close}>Ẩn lịch sử lượt</button>
    </div>
    {detail.state}
    {data && (
      <>
        <p>{label(data.eventType)} · {label(data.source)}{data.missingRequestId && " · Đơn bổ sung #" + data.missingRequestId}</p>
        <ol className="am-log-history">
          <li><LogFacts title="Log gốc" version={data.raw} /></li>
          {data.revisions.items.map(version => <li key={version.revisionNo}>
            <LogFacts title={`Phiên ${version.revisionNo} · ${version.voided ? "Đã hủy" : "Hiệu chỉnh"}`} version={version} />
          </li>)}
        </ol>
        <PageNav page={data.revisions} change={turn} title="Phân trang hiệu chỉnh" />
      </>
    )}
  </>;
}

function LogFacts({title,version}: {title:string;version:LogVersion}) {
  return (
    <>
      <h3>{title}</h3>
      <dl className="am-evidence-facts">
        {version.previousEventAt && <div><dt>Giờ trước thao tác</dt><dd>{timestamp(version.previousEventAt,version.timezone)}</dd></div>}
        <div><dt>{version.revisionNo ? "Giờ tại phiên này" : "Giờ gốc"}</dt><dd>{timestamp(version.eventAt,version.timezone)}</dd></div>
        <div><dt>Ghi bởi</dt><dd>{version.actorId ? "Tài khoản #" + version.actorId : "—"}</dd></div>
        <div><dt>Thời điểm lưu</dt><dd>{timestamp(version.recordedAt,version.timezone)}</dd></div>
        <div><dt>Lý do</dt><dd>{version.reason ?? "—"}</dd></div>
        {version.evidenceAssetId && <div><dt>Minh chứng</dt><dd>#{version.evidenceAssetId}</dd></div>}
      </dl>
    </>
  );
}

function PageNav({page,change,title}: {page:Page<unknown>;change:(page:number)=>void;title:string}) {
  if (page.total <= page.size && page.page === 0) return null;
  return <Pagination label={title} onPrevious={page.page > 0 ? () => change(page.page-1) : undefined}
    onNext={(page.page+1)*page.size < page.total ? () => change(page.page+1) : undefined}>{page.total} mục</Pagination>;
}
