import { useState } from "react";
import { Modal, EmptyState, Pagination, TableScroll } from "../../components/Common";
import { Icon } from "../../components/Icon";
import { useAuth } from "../../context/AuthContext";
import { timestamp } from "../../utils/localDateTime";
import { useData } from "./data";
import { date, duration, eventTime, label, nextDate, time } from "./format";
import type { Calculation, Day, Overview, Period, Result, Shift } from "./types";

export interface HistoryRow { day: Day; shift: Shift; result?: Result }
interface Page<T> { page: number; size: number; total: number; items: T[] }
interface LogVersion { eventAt: string; revisionNo: number; reason: string | null; voided: boolean; recordedAt: string }
interface Log { logId: number; source: string; eventType: string; status: string; effective: LogVersion }
interface LogHistory { source: string; eventType: string; excluded: boolean; raw: LogVersion; effective: LogVersion; revisions: Page<LogVersion>; relatedWorkDates: string[] }

function historyRows(data: Overview): HistoryRow[] {
  return data.days.filter(day => day.workDate <= data.businessDate).flatMap(day => day.shifts.map(shift => ({day, shift,
    result: day.attendance?.calculation?.results.find(r => r.slot === shift.slot)})))
    .sort((a,b) => b.day.workDate.localeCompare(a.day.workDate) || (a.shift.slot === b.shift.slot ? 0 : a.shift.slot === "MORNING_SHIFT" ? -1 : 1));
}
export function History({ data, period, requestMissing }: { data: Overview; period?: Period; requestMissing?: (row: HistoryRow) => void }) {
  const [search, setSearch] = useState("");
  const [slot, setSlot] = useState(""), [status, setStatus] = useState("");
  const [page, setPage] = useState(0), [selected, select] = useState<HistoryRow>();
  const query = search.trim().toLowerCase();
  const rows = historyRows(data).filter(r =>
    (!query || [date(r.day.workDate), r.day.workDate, label(r.shift.slot)].some(value => value.toLowerCase().includes(query))) &&
    (!slot || r.shift.slot === slot) &&
    (!status || r.result?.completion === status || r.result?.presence === status || r.day.attendance?.status === status));
  const lastPage = Math.max(0, Math.ceil(rows.length / 10) - 1), current = Math.min(page,lastPage);
  return <section className="panel ma-panel ma-history">
    <div className="ma-history-heading">
      <div><h2>Lịch sử chấm công</h2><p>{date(data.from)} – {date(nextDate(data.to,-1))}</p></div>
      {period && <span className="ma-period-state" aria-label="Trạng thái kỳ công">{label(period.state)}</span>}
    </div>
    <div className="ma-toolbar">
      <div className="search-box">
        <Icon name="search" />
        <input type="search" aria-label="Tìm theo ngày hoặc ca" placeholder="Tìm theo ngày hoặc ca" value={search}
          onChange={event => { setSearch(event.target.value); setPage(0); }} />
      </div>
      <label>Ca làm việc<select value={slot} onChange={e => {setSlot(e.target.value);setPage(0);}}><option value="">Tất cả ca</option>{["MORNING_SHIFT","AFTERNOON_SHIFT"].map(s => <option key={s} value={s}>{label(s)}</option>)}</select></label>
      <label>Trạng thái<select value={status} onChange={e => {setStatus(e.target.value);setPage(0);}}><option value="">Tất cả trạng thái</option>{["COMPLETE","INCOMPLETE","NO_ATTENDANCE","ATTENDED","ABSENT","EXCUSED_LEAVE","NOT_REQUIRED","NOT_CALCULATED","STALE"].map(s => <option key={s} value={s}>{label(s)}</option>)}</select></label></div>
    {!rows.length ? <EmptyState title="Chưa có ca phù hợp" description="Thay đổi khoảng ngày hoặc bộ lọc để xem dữ liệu." /> : <>
      <TableScroll label="Lịch sử chấm công"><table><thead><tr>{["Ngày / ca","Giờ vào","Giờ ra","Thời gian ghi nhận","Kết quả","Lượt / vi phạm","Thao tác"].map(h => <th key={h} scope="col">{h}</th>)}</tr></thead><tbody>
        {rows.slice(current*10,current*10+10).map((r) => <tr key={r.day.workDate+r.shift.slot}>
          <td>{date(r.day.workDate)}<small>{label(r.shift.slot)} · {time(r.shift.startTime)}–{time(r.shift.endTime)}</small></td>
          <td>{eventTime(r.result?.effectiveCheckIn)}</td><td>{eventTime(r.result?.effectiveCheckOut)}</td><td>{duration(r.result?.normalWorkingSeconds)}</td>
          <td>{r.result ? label(r.result.presence) : label(r.day.attendance?.status)}</td><td>{r.result ? label(r.result.completion) : "—"}<small>{[r.result?.lateViolation && "Đi muộn",r.result?.earlyLeaveViolation && "Về sớm"].filter(Boolean).join(" · ")}</small></td>
          <td><button className="text-button" onClick={() => select(r)} aria-label={`Chi tiết ${date(r.day.workDate)} ${label(r.shift.slot)}`}>Chi tiết</button></td>
        </tr>)}
      </tbody></table></TableScroll>
      <Pager page={current} total={rows.length} size={10} change={setPage} />
    </>}
    {selected && <AttendanceDetail row={selected} periods={data.periods} close={() => select(undefined)} requestMissing={requestMissing ? () => {select(undefined);requestMissing(selected);} : undefined} />}
  </section>;
}
function Pager({page,total,size,change,label = "Phân trang lịch sử chấm công"}: {page:number;total:number;size:number;change:(n:number)=>void;label?:string}) {
  const first = page * size + 1;
  const last = Math.min((page + 1) * size, total);
  return (
    <Pagination label={label} onPrevious={page > 0 ? () => change(page - 1) : undefined}
      onNext={last < total ? () => change(page + 1) : undefined}>
      {total ? `${first}–${last} / ${total}` : "Chưa có dữ liệu"}
    </Pagination>
  );
}
function AttendanceDetail({row,periods,close,requestMissing}:{row:HistoryRow;periods:Overview["periods"];close:()=>void;requestMissing?:()=>void}) {
  const {account}=useAuth();
  const [logId,setLog]=useState<number>();
  const [page,setPage]=useState(0),[historyPage,setHistoryPage]=useState(0);
  const path=`/api/attendance/employees/${account!.employeeId}`;
  const interval=new URLSearchParams({from:row.day.workDate,to:nextDate(row.day.workDate),page:String(page),size:"10"});
  const logs=useData<{logs:Page<Log>}>(logId ? null : `${path}/logs?${interval}`);
  const history=useData<{calculations:Page<Calculation & {calculatedAt:string}>}>(logId ? null : `${path}/results/history?${new URLSearchParams({from:row.day.workDate,to:nextDate(row.day.workDate),page:String(historyPage),size:"5"})}`);
  const r=row.result, calculation=row.day.attendance?.calculation;
  return <Modal title={logId ? `Nguồn log #${logId}` : `Chi tiết ${date(row.day.workDate)} · ${label(row.shift.slot)}`} onClose={close} containerClassName="ma-dialog">
    {logId ? <LogDetails path={`${path}/logs/${logId}`} back={() => setLog(undefined)} /> : <>
      <dl className="ma-detail"><dt>Lịch làm việc</dt><dd>{row.day.scheduleName ?? "Chưa xác định"}</dd><dt>Giờ theo lịch</dt><dd>{time(row.shift.startTime)}–{time(row.shift.endTime)}</dd>
        <dt>Giờ vào / ra hiệu lực</dt><dd>{eventTime(r?.effectiveCheckIn)} / {eventTime(r?.effectiveCheckOut)}</dd><dt>Lượt / kết quả</dt><dd>{r ? `${label(r.completion)} / ${label(r.presence)}` : label(row.day.attendance?.status)}</dd>
        <dt>Yêu cầu chấm công</dt><dd>{label(r?.requirement)}</dd><dt>Kỳ công liên quan</dt><dd>{periods.filter(p => row.day.workDate>=p.startDate && row.day.workDate<=p.endDate).map(p => `${date(p.startDate)}–${date(p.endDate)} · ${label(p.state)}`).join("; ") || "Chưa có kỳ công"}</dd>
        <dt>Muộn / về sớm</dt><dd>{r?.lateSeconds == null ? "—" : `${Math.floor(r.lateSeconds/60)} phút`} / {r?.earlyLeaveSeconds == null ? "—" : `${Math.floor(r.earlyLeaveSeconds/60)} phút`}</dd>
        <dt>Thời gian làm việc bình thường</dt><dd>{duration(r?.normalWorkingSeconds)}</dd><dt>Nguồn kết quả</dt><dd>{calculation ? `${calculation.sourceType === "CORRECTED" ? "Hiệu chỉnh" : "Gốc"} · phiên ${calculation.revisionNo}` : "Chưa có phiên hiện hành"}</dd>
      </dl>
      {!!row.day.diagnostics.length && <p>{row.day.diagnostics.map(label).join(" · ")}</p>}
      {row.day.attendance?.openBlockingIssues.map(issue => <p className="ma-blocker" key={issue.id}>{label(issue.code)}</p>)}
      <h3>Dấu vết chấm công trong ngày</h3><p>Log chỉ đọc. Giờ hiệu lực được chọn từ các lượt khớp ca; lượt ngoài ca vẫn được giữ.</p>
      {logs.state ?? (logs.data && <><TableScroll label="Dấu vết chấm công trong ngày"><table><thead><tr><th>Sự kiện</th><th>Thời điểm</th><th>Nguồn</th><th>Trạng thái</th><th>Khớp ca</th><th>Thao tác</th></tr></thead><tbody>
        {logs.data.logs.items.map(log => <tr key={log.logId}><td>{label(log.eventType)}</td><td>{timestamp(log.effective.eventAt)}</td><td>{label(log.source)}</td><td>{label(log.status)}</td><td>{label(calculation?.matches.find(m => m.logId === log.logId)?.status)}</td><td><button className="text-button" onClick={() => setLog(log.logId)}>Nguồn log #{log.logId}</button></td></tr>)}
      </tbody></table></TableScroll>{!logs.data.logs.total && <p>Chưa có lượt chấm công trong ngày.</p>}<Pager label="Phân trang dấu vết chấm công" page={page} total={logs.data.logs.total} size={10} change={setPage}/></>)}
      <h3>Lịch sử tính công</h3>{history.state ?? (history.data && <>{history.data.calculations.items.map(v => <p key={v.sourceType+v.id}>{v.sourceType === "CORRECTED" ? "Hiệu chỉnh" : "Gốc"} · phiên {v.revisionNo} · {timestamp(v.calculatedAt)} · {v.current ? "Hiện hành" : "Lịch sử"}</p>)}
        {!history.data.calculations.total && <p>Chưa có phiên tính công.</p>}<Pager label="Phân trang lịch sử tính công" page={historyPage} total={history.data.calculations.total} size={5} change={setHistoryPage}/></>)}
      <footer className="ma-toolbar"><button className="button button-secondary" data-cancel onClick={close}>Đóng</button>{requestMissing && <button className="button button-primary" onClick={requestMissing}>Đề nghị bổ sung chấm công</button>}</footer>
    </>}
  </Modal>;
}
function LogDetails({path,back}:{path:string;back:()=>void}) {
  const [page,setPage]=useState(0);
  const log=useData<LogHistory>(`${path}?page=${page}&size=10`);
  return <>{log.state ?? (log.data && <><dl className="ma-detail"><dt>Sự kiện / nguồn</dt><dd>{label(log.data.eventType)} / {label(log.data.source)}</dd>
    <dt>Thời điểm gốc</dt><dd>{timestamp(log.data.raw.eventAt)}</dd><dt>Thời điểm hiệu lực</dt><dd>{timestamp(log.data.effective.eventAt)}</dd>
    <dt>Hiệu lực</dt><dd>{log.data.excluded ? "Đã loại khỏi tính công, giữ nguyên log gốc" : log.data.effective.voided ? "Đã hủy hiệu lực" : "Đang được giữ làm bằng chứng"}</dd>
    <dt>Ngày liên quan</dt><dd>{log.data.relatedWorkDates.map(date).join(", ")}</dd></dl>
    <h3>Lịch sử hiệu chỉnh</h3>{log.data.revisions.items.map(v => <p key={v.revisionNo}>Phiên {v.revisionNo} · {timestamp(v.eventAt)} · {v.voided ? "Hủy hiệu lực" : "Hiệu chỉnh"} · {v.reason}</p>)}
    {!log.data.revisions.total && <p>Chưa có hiệu chỉnh.</p>}<Pager label="Phân trang lịch sử hiệu chỉnh" page={page} total={log.data.revisions.total} size={10} change={setPage}/></>)}
    <button className="button button-secondary" onClick={back}>Quay lại ca làm việc</button></>;
}
