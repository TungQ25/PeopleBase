import { useState, type ReactNode } from "react";
import { Alert,EmptyState,Pagination,TableScroll } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { date,label } from "../my-attendance/format";
import { useData } from "../my-attendance/data";
import { periodRoot } from "./periodData";
import { latestPublications,periodEventNames,publicationChanges,publicationTime,validPublicationPair,
  type History,type PeriodEvent,type PublicationComparison,type PublishedResult } from "./publishedPeriodData";
import type { Period } from "./periodRules";

export function PeriodHistory({history,state,period,timezone,view}:{
  history?:History;state:ReactNode;period:Period;timezone:string;view:(number:number)=>void;
}) {
  const versions = latestPublications(history?.versions ?? []);
  if (!history) return <>{state}</>;
  return <>
    {versions.length ? <TableScroll label="Lịch sử phiên bản đã chốt">
      <table className="ws-period-table">
        <thead><tr>{["Phiên","Sự kiện","Người chốt / Thời điểm","Trạng thái","Thao tác"].map(name => <th key={name} scope="col">{name}</th>)}</tr></thead>
        <tbody>{versions.map(version => <tr key={version.periodVersionId}>
          <td><strong>Phiên {version.versionNo}</strong></td>
          <td>{version.versionNo === 1 ? "Chốt lần đầu" : "Chốt lại"}
            {history.reopens.filter(event => event.versionNo===version.versionNo).map(event =>
              <small key={event.reopenedAt}>Mở lại {timestamp(event.reopenedAt,timezone)} · Tài khoản #{event.reopenedById}</small>)}</td>
          <td>{version.finalizedById ? "Tài khoản #"+version.finalizedById : "—"}
            {version.finalizedAt && <small>{timestamp(version.finalizedAt,timezone)}</small>}</td>
          <td>{period.currentFinalizedVersionNo===version.versionNo ? "Công bố gần nhất" : "Lịch sử"}</td>
          <td><button className="text-button" onClick={() => view(version.versionNo)}>Xem kết quả phiên {version.versionNo}</button></td>
        </tr>)}</tbody>
      </table>
    </TableScroll> : <EmptyState title="Kỳ chưa có phiên đã chốt" description="Lịch sử sẽ hiển thị các phiên sau khi công bố." />}
    {versions.length >= 2 &&
      <CompareVersions key={versions.map(v=>v.versionNo).join(",")} period={period} versions={versions} />}
    {versions.length === 1 && <Alert type="info">Cần thêm một phiên đã chốt để so sánh.</Alert>}
    <PeriodAudit events={history.events} timezone={timezone} />
  </>;
}

function CompareVersions({period,versions}:{period:Period;versions:ReturnType<typeof latestPublications>}) {
  const [before,setBefore] = useState(versions[1].versionNo);
  const [after,setAfter] = useState(versions[0].versionNo);
  const [page,turn] = useState(0);
  const valid = validPublicationPair(before,after,versions);
  const params = new URLSearchParams({fromVersion:String(before),toVersion:String(after),page:String(page),size:"10"});
  const comparison = useData<PublicationComparison>(valid ? periodRoot+"/"+period.id+"/version-comparison?"+params : null);
  const result = comparison.data;
  return <>
    <section className="panel" aria-label="So sánh phiên bản">
      <h3>So sánh phiên bản</h3>
      <div className="ws-publication-pair">
        <label>Phiên trước<select value={before} onChange={e=>{setBefore(Number(e.target.value));turn(0);}}>
          {versions.map(version => <option value={version.versionNo} key={version.versionNo}>Phiên {version.versionNo}</option>)}
        </select></label>
        <label>Phiên sau<select value={after} onChange={e=>{setAfter(Number(e.target.value));turn(0);}}>
          {versions.map(version => <option value={version.versionNo} key={version.versionNo}>Phiên {version.versionNo}</option>)}
        </select></label>
      </div>
      {!valid && <Alert type="warning">Chọn phiên trước có số nhỏ hơn phiên sau.</Alert>}
      {comparison.state}
      {result && <>
        <TableScroll label="Tổng hợp so sánh phiên">
          <table className="ws-metric-table">
            <thead><tr><th scope="col">Chỉ số</th><th scope="col">Phiên {before}</th><th scope="col">Phiên {after}</th></tr></thead>
            <tbody>
              <tr><td>Kết quả ca</td><td>{result.beforeSummary.resultCount}</td><td>{result.afterSummary.resultCount}</td></tr>
              <tr><td>Nhân viên trong phiên</td><td>{result.beforeSummary.employeeCount}</td><td>{result.afterSummary.employeeCount}</td></tr>
              <tr><td>Ngày công công bố</td><td>{result.beforeSummary.employeeDayCount ?? "—"}</td><td>{result.afterSummary.employeeDayCount ?? "—"}</td></tr>
            </tbody>
          </table>
        </TableScroll>
        <p>{result.affectedEmployees} nhân viên có thay đổi · {result.changedSourceDays} ngày công đổi tham chiếu nguồn</p>
        <p>{result.added} ca thêm · {result.removed} ca bỏ · {result.resultChanged} ca đổi kết quả · {result.sourceOnly} ca chỉ đổi nguồn</p>
        {result.changes.items.length ? <TableScroll label="Chi tiết chênh lệch">
          <table className="ws-period-table">
            <thead><tr>{["Nhân viên / Ca","Thay đổi","Trước","Sau"].map(name => <th key={name} scope="col">{name}</th>)}</tr></thead>
            <tbody>{result.changes.items.map(change => <tr key={change.employeeId+"/"+change.workDate+"/"+change.slot}>
              <td>{change.employeeName}<small>{change.employeeCode} · {date(change.workDate)} · {label(change.slot)}</small></td>
              <td>{publicationChanges[change.change]}</td>
              <td>{change.before ? <Outcome result={change.before} /> : "—"}</td>
              <td>{change.after ? <Outcome result={change.after} /> : "—"}</td>
            </tr>)}</tbody>
          </table>
        </TableScroll> : <p>{result.changedSourceDays ? "Tham chiếu thay đổi ở ngày công không có kết quả ca." : "Hai phiên có cùng kết quả và tham chiếu nguồn."}</p>}
        {result.changes.total > result.changes.size && <Pagination label="Phân trang chênh lệch phiên"
          onPrevious={page>0 ? () => turn(page-1) : undefined}
          onNext={(page+1)*result.changes.size<result.changes.total ? () => turn(page+1) : undefined}>
          {result.changes.total} ca khác nhau · Trang {page+1}
        </Pagination>}
      </>}
    </section>
    <Alert type="info">Phần so sánh dùng kết quả và tham chiếu ngày công đã công bố. Đối soát phạm vi và số tiền theo kỳ lương thực hiện ở nghiệp vụ lương.</Alert>
  </>;
}

function Outcome({result}:{result:PublishedResult}) {
  const {outcome,source} = result;
  const minutes = (seconds:number) => new Intl.NumberFormat("vi-VN",{maximumFractionDigits:3}).format(seconds/60);
  return <>
    {label(outcome.presence)} · {label(outcome.completion)}
    <small>{publicationTime(outcome.checkIn,outcome.timezone)} – {publicationTime(outcome.checkOut,outcome.timezone)}
      {outcome.completion === "COMPLETE" && outcome.workingSeconds != null && ` · ${minutes(outcome.workingSeconds)} phút`}</small>
    {(outcome.late || outcome.early) && <small>
      {outcome.late ? `Muộn ${minutes(outcome.lateSeconds)} phút ` : ""}
      {outcome.early ? `Sớm ${minutes(outcome.earlyLeaveSeconds)} phút` : ""}
    </small>}
    {outcome.coveringReason && <small>{label(outcome.coveringReason)}</small>}
    <small>{source.type === "CORRECTED" ? "Hiệu chỉnh" : source.type === "LEGACY" ? "Bản công cũ" : "Gốc"} ·
      {source.runId ? ` Phiên tính #${source.runId}` : ` Kết quả #${source.resultId}`}
      {source.correctionId ? ` · Nguồn hiệu chỉnh #${source.correctionId}` : ""}
    </small>
  </>;
}

export function PeriodAudit({events,timezone}:{events:PeriodEvent[];timezone:string}) {
  return <section className="panel" aria-label="Lịch sử xử lý kỳ">
    <h3>Lịch sử xử lý kỳ</h3>
    {events.length ? <ol className="am-log-history">{events.slice().reverse().map((event,i) => <li key={event.occurredAt+i}>
      <strong>{periodEventNames[event.action] ?? event.action}</strong>
      <p>{timestamp(event.occurredAt,timezone)} · Tài khoản #{event.actorId}
        {event.periodVersionId ? " · Bản ghi phiên #"+event.periodVersionId : ""}</p>
      {event.previousState && event.state && <p>{label(event.previousState)} → {label(event.state)}
        {event.previousVersion && event.version ? ` · Dữ liệu kỳ ${event.previousVersion} → ${event.version}` : ""}</p>}
      <p>{event.reason}</p>
    </li>)}</ol> : <p>Chưa có sự kiện xử lý kỳ.</p>}
  </section>;
}
