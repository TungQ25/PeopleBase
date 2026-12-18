import { useState } from "react";
import { Alert,EmptyState,Pagination,TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { date,label,range } from "../my-attendance/format";
import { message,post,useData } from "../my-attendance/data";
import { Command } from "./Command";
import { field } from "./field";
import { Closing } from "./Closing";
import { PeriodAudit,PeriodHistory } from "./PeriodHistory";
import { PeriodDecision } from "./PeriodDecision";
import { PublishedPeriod } from "./PublishedPeriod";
import type { History } from "./publishedPeriodData";
import { cycleEnd,type Cycle,type Period } from "./periodRules";
import { periodRoot,type PeriodItem,type PeriodWorkspace } from "./periodData";
import "./management.css";
import "../schedules/periods.css";

type Selection = {id:number;businessDate:string;timezone:string;startReview:boolean};

export function Periods() {
  const {can} = useAuth();
  const [cycleId,cycle] = useState("");
  const [state,status] = useState("");
  const [span,dates] = useState<{from:string;to:string}>();
  const [page,turn] = useState(0);
  const [selected,open] = useState<Selection>();
  const [notice,show] = useState("");
  const [error,fail] = useState("");
  const [revision,refresh] = useState(0);
  const [create,newPeriod] = useState(false);
  const query = new URLSearchParams({page:String(page),size:"8"});
  if (cycleId) query.set("cycleId",cycleId);
  if (state) query.set("state",state);
  if (span) {query.set("from",span.from);query.set("to",span.to);}
  const result = useData<PeriodWorkspace>(periodRoot + "/workspace?" + query,revision);
  const data = result.data;
  const [choices,remember] = useState<PeriodWorkspace["cycles"]>([]);
  if (data && data.cycles !== choices) remember(data.cycles);
  const done = (text:string) => {show(text);refresh(n => n+1);};

  return <div className="ws-periods">
    {notice && <Alert type="success" onClose={() => show("")}>{notice}</Alert>}
    {selected ? <PeriodDetail key={selected.id} {...selected} revision={revision} done={done}
      back={() => open(undefined)} reload={() => refresh(n => n+1)} /> :
      <>
        <form className="ws-period-filters" onSubmit={event => {
          event.preventDefault();
          const form = new FormData(event.currentTarget);
          const from = field(form,"from"), to = field(form,"to");
          try {
            if (from || to) range(from,to);
            dates(from && to ? {from,to} : undefined);
            turn(0);fail("");
          } catch (error) {fail(message(error));}
        }}>
          <label>Chu kỳ<select value={cycleId} onChange={e => {cycle(e.target.value);turn(0);}}>
            <option value="">Tất cả chu kỳ được xem</option>
            {choices.map(c => <option key={c.id} value={c.id}>{c.code} · Phiên {c.revisionNo}</option>)}
          </select></label>
          <label>Trạng thái<select value={state} onChange={e => {status(e.target.value);turn(0);}}>
            <option value="">Tất cả trạng thái</option>
            {["OPEN","REVIEWING","FINALIZED","REOPENED"].map(value => <option key={value} value={value}>{label(value)}</option>)}
          </select></label>
          <fieldset><legend>Khoảng ngày</legend><div className="ws-period-date-range">
            <label>Từ ngày<DateTimeField name="from" defaultValue={span?.from} /></label>
            <label>Đến ngày<DateTimeField name="to" defaultValue={span?.to} /></label>
            <button className="button button-secondary">Tra cứu</button>
          </div></fieldset>
        </form>
        {error && <Alert>{error}</Alert>}
        {result.state}
        {data && (data.periods.items.length ? <TableScroll label="Danh sách kỳ công">
          <table className="ws-period-table">
            <thead><tr>{["Kỳ công","Khoảng ngày","Trạng thái","Chặn chốt","Thao tác"].map(text => <th key={text} scope="col">{text}</th>)}</tr></thead>
            <tbody>{data.periods.items.map(({period:p,cycle,openPeriodIssues,canReview}) => {
              const select = (startReview:boolean) => open({id:p.id,businessDate:data.businessDate,timezone:data.timezone,startReview});
              return <tr key={p.id}>
                <td><strong>Kỳ #{p.id}</strong><small>{cycle.code} · Phiên chu kỳ {cycle.revisionNo}</small></td>
                <td>{date(p.startDate)} – {date(p.endDate)}</td>
                <td>{label(p.state)}{p.currentFinalizedVersionNo != null && <small>Đã chốt phiên {p.currentFinalizedVersionNo}</small>}</td>
                <td>{p.state === "FINALIZED" ? "—" : openPeriodIssues > 0 ? `${openPeriodIssues} ngoại lệ gắn kỳ` : "Xem điều kiện"}</td>
                <td><div className="ws-tools">
                  <button className="text-button" onClick={() => select(false)}>
                    {p.state === "REVIEWING" ? "Xem rà soát" : "Xem kỳ"}
                  </button>
                  {canReview && <button className="text-button" onClick={() => select(true)}>Bắt đầu rà soát</button>}
                </div></td>
              </tr>;
            })}</tbody>
          </table>
        </TableScroll> : <EmptyState title="Không có kỳ công phù hợp" description="Đổi bộ lọc để tra cứu kỳ trong phạm vi được xem." />)}
        {data && <Pagination label="Phân trang kỳ công"
          onPrevious={page > 0 ? () => turn(page-1) : undefined}
          onNext={(page+1)*data.periods.size < data.periods.total ? () => turn(page+1) : undefined}>
          {data.periods.total} kỳ · Trang {page+1}
        </Pagination>}
        {can("attendance.manage_period",nonSelfScopes) && <div className="ws-tools">
          <button className="button button-secondary" onClick={() => newPeriod(true)}>Tạo kỳ</button>
        </div>}
        <Alert type="info">Kỳ mở hoặc đã mở lại phải qua rà soát trước khi chốt. Thao tác toàn kỳ cần quyền bao phủ mọi nhân viên và ngày công liên quan.</Alert>
        {create && <CreatePeriod initialCycle={cycleId} close={() => newPeriod(false)} done={done} />}
      </>}
  </div>;
}

function PeriodDetail({id,revision,businessDate,timezone,startReview,done,back,reload}:Selection & {
  revision:number;done:(text:string)=>void;back:()=>void;reload:()=>void;
}) {
  const [requestKey,setRequestKey] = useState<string>();
  const [view,showView] = useState<"main"|"history"|"published">("main");
  const [selectedSequence,selectSequence] = useState<number>();
  const [reopen,showReopen] = useState(false);
  const result = useData<PeriodItem>(periodRoot+"/"+id+"/workspace",revision);
  const history = useData<History>(periodRoot+"/"+id+"/history",revision);
  const item = result.data;
  const period = item?.period;
  const finalized = period?.state === "FINALIZED";
  const sequence = view === "published" ? selectedSequence : finalized ? period.currentFinalizedVersionNo : null;
  const title = view === "history" ? "Lịch sử phiên bản đã chốt" : sequence ? "Kết quả kỳ công đã chốt" : "Rà soát kỳ công";
  return <div className="ws-periods">
    <div className="ws-period-heading"><h2>{title}</h2>
      <button className="button button-secondary" onClick={view==="main" ? back : () => showView("main")}>
        {view==="main" ? "Về danh sách kỳ" : "Về kỳ công"}
      </button></div>
    {result.state}
    {item && period && <>
      <dl className="ws-period-facts">
        <div><dt>Kỳ công</dt><dd>#{id} · {item.cycle.code}</dd></div>
        <div><dt>Khoảng ngày</dt><dd>{date(period.startDate)} – {date(period.endDate)}</dd></div>
        <div><dt>Trạng thái kỳ</dt><dd>{label(period.state)}{period.currentFinalizedVersionNo!=null
          ? ` · Công bố gần nhất phiên ${period.currentFinalizedVersionNo}` : ` · Phiên bản dữ liệu ${period.version}`}</dd></div>
      </dl>
      {view==="history" ? <PeriodHistory history={history.data} state={history.state} period={period} timezone={timezone}
        view={number => {selectSequence(number);showView("published");}} /> : <>
        {sequence ? <PublishedPeriod key={sequence} period={period} sequence={sequence} timezone={timezone} revision={revision} />
          : finalized ? <Alert type="warning">Chưa xác minh được phiên đã chốt của kỳ.</Alert>
          : <Closing item={item} businessDate={businessDate} timezone={timezone} startReview={startReview} done={done}
              revision={revision} reload={reload} requestKey={requestKey} setRequestKey={setRequestKey} history={history.data} historyState={history.state} />}
        <div className="ws-tools">
          <button className="button button-secondary" onClick={() => showView("history")}>Lịch sử phiên bản</button>
          {finalized && item.canReopen && sequence===period.currentFinalizedVersionNo &&
            <button className="button button-secondary" onClick={() => showReopen(true)}>Mở lại kỳ</button>}
        </div>
        {finalized && item.reopenBlocker && <Alert type="warning">{item.reopenBlocker}</Alert>}
        {sequence && <>{history.state}{history.data && <PeriodAudit events={history.data.events} timezone={timezone} />}</>}
      </>}
      {reopen && item.canReopen && <PeriodDecision item={item} action="reopen" timezone={timezone}
        close={() => showReopen(false)} refresh={() => {showReopen(false);reload();}}
        saved={text => {showReopen(false);showView("main");done(text);}} />}
    </>}
  </div>;
}

function CreatePeriod({initialCycle,close,done}:{initialCycle:string;close:()=>void;done:(text:string)=>void}) {
  const {can} = useAuth();
  const cycles = useData<Cycle[]>(can("attendance.manage_cycle",["ORGANIZATION"]) ? "/api/attendance/cycles" : null);
  return <Command title="Tạo kỳ công" close={close} done={done} containerClassName="am-manual-dialog"
    submit={async (form,_,reason) => {
      const cycleId = Number(field(form,"cycle"));
      const startDate = field(form,"start");
      const cycle = cycles.data?.find(item => item.id === cycleId);
      if (cycle) cycleEnd(cycle,startDate);
      const result = await post<Period & {employeeCount:number}>(periodRoot,{cycleId,startDate,reason});
      return `Đã tạo kỳ #${result.id} · ${date(result.startDate)} – ${date(result.endDate)} · ${result.employeeCount} nhân viên.`;
    }}>
    {cycles.state}
    <label>Chu kỳ{cycles.data ? <select name="cycle" required defaultValue={initialCycle}>
      <option value="">Chọn chu kỳ</option>
      {cycles.data.map(item => <option key={item.id} value={item.id}>{item.code} · Phiên {item.revisionNo}</option>)}
    </select> : <input name="cycle" type="number" min={1} required defaultValue={initialCycle} />}</label>
    <label>Ngày đầu kỳ<DateTimeField name="start" required /></label>
  </Command>;
}
