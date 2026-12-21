import { useId, useState, type ReactNode } from "react";
import { useSearchParams } from "react-router-dom";
import { Alert, EmptyState, PageHeader, Pagination, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { date } from "../my-attendance/format";
import { useData } from "../my-attendance/data";
import { OvertimeRequestEditor } from "./OvertimeRequestEditor";
import { overtimeDuration, states, type Context, type Row } from "./model";
import { OvertimeStatus } from "./PersonalRequestContent";

type Usage = { confirmedSeconds: number; committedSeconds: number };
type Overview = {
  businessDate: string;
  month: string;
  totals: { requestedSeconds: number; approvedSeconds: number; confirmedSeconds: number; pendingConfirmation: number };
  policy: { code: string; revision: number; monthMinutes: number; yearMinutes: number; normalDayMinutes: number;
    dayOffMinutes: number; holidayMinutes: number; weekMinutes: number; cycleMinutes: number } | null;
  currentMonth: Usage;
  currentYear: Usage;
};
type Props = { employee: number; renderDetail: (id: number, ctx: Context, write: boolean, cancel: boolean) => ReactNode };
const root = "/api/me/overtime";
const monthLabel = (value: string) => value.split("-").reverse().join("/");
const columns = ["Mã đơn", "Ngày làm thêm", "Đề nghị", "Đã duyệt", "Đã xác nhận", "Trạng thái", "Thao tác"];
const pageSize = 15;

export function PersonalOvertime(props: Props) {
  const [revision, refresh] = useState(0);
  const [notice, show] = useState("");
  const { data, state } = useData<Overview>(root);
  return data ? <Workspace {...props} overview={data} revision={revision} reload={(text) => {
    show(text);
    refresh((value) => value+1);
  }} notice={notice} /> : <div className="page ot"><PageHeader title="Tăng ca của tôi" />{state}</div>;
}

function Workspace({ employee, renderDetail, overview, revision, reload, notice }: Props & {
  overview: Overview; revision: number; reload: (text: string) => void; notice: string;
}) {
  const { can } = useAuth();
  const [params] = useSearchParams();
  const monthField = useId();
  const write = can("overtime.create",["SELF"]);
  const [month, chooseMonth] = useState(overview.month);
  const [status, chooseStatus] = useState("");
  const [pages, turn] = useState<number[]>([]);
  const [selection, open] = useState<{ id: number; cancel?: boolean } | undefined>(() =>
    write && params.get("action") === "create" ? { id: 0 } : undefined);
  const selected = useData<Overview>(month !== overview.month || revision > 0 ? root + "?month=" + month : null,revision);
  const { data, state } = useData<{items: Row[]; nextBeforeId: number | null}>(root + "/requests?" + new URLSearchParams({
    month, limit:String(pageSize), ...(status && {status}), ...(pages.length && {beforeId:String(pages.at(-1))}),
  }),revision);
  const totals = month === overview.month && revision === 0 ? overview.totals : selected.data?.totals;
  const ctx: Context = {
    employee, management:false, url:"/api/overtime/employees/" + employee + "/requests",
    close:() => open(undefined),
    done:(text) => { open(undefined); turn([]); reload(text); },
  };
  const next = data?.nextBeforeId;
  const first = pages.length * pageSize + 1;
  return (
    <div className="page ot personal-ot">
      <PageHeader title="Tăng ca của tôi" description="Theo dõi đơn và thời gian làm thêm đã xác nhận."
        action={write && <button type="button" className="button button-primary" onClick={() => open({ id: 0 })}>Tạo đơn tăng ca</button>} />
      {notice && <Alert type="success">{notice}</Alert>}
      {selected.state}
      {totals && <dl className="personal-ot-metrics" aria-label={"Tổng quan tháng " + monthLabel(month)}>
        <div className="panel"><dt>Giờ đề nghị</dt><dd>{overtimeDuration(totals.requestedSeconds)}</dd><small>Tháng {monthLabel(month)}</small></div>
        <div className="panel"><dt>Giờ đã duyệt</dt><dd>{overtimeDuration(totals.approvedSeconds)}</dd><small>Khung duyệt còn hiệu lực</small></div>
        <div className="panel"><dt>Thực tế đã xác nhận</dt><dd>{overtimeDuration(totals.confirmedSeconds)}</dd><small>Phiên xác nhận hiện hành</small></div>
        <div className="panel"><dt>Chờ xác nhận</dt><dd>{totals.pendingConfirmation}</dd><small>Khoảng đã duyệt, gồm cả quá hạn</small></div>
      </dl>}
      <Limits overview={selected.data ?? overview} />
      <section className="panel ws-panel personal-ot-list" aria-label="Lịch sử đơn tăng ca cá nhân">
        <div className="personal-ot-filters">
          <h2>Đơn tăng ca của tôi</h2>
          <div className="personal-ot-filter">
            <label htmlFor={monthField}>Tháng</label>
            <DateTimeField id={monthField} kind="month" defaultValue={month} required onValue={(value) => {
              if (value) { chooseMonth(value); turn([]); }
            }} />
          </div>
          <label className="personal-ot-filter">Trạng thái<select value={status} onChange={(event) => { chooseStatus(event.target.value); turn([]); }}>
            <option value="">Tất cả</option>
            {Object.entries(states).map(([value,label]) => <option key={value} value={value}>{label}</option>)}
          </select></label>
        </div>
        {state}
        {data && (data.items.length ? <TableScroll label="Danh sách đơn tăng ca">
          <table>
            <thead><tr>{columns.map((column) => <th scope="col" key={column}>{column}</th>)}</tr></thead>
            <tbody>{data.items.map((row) => <tr key={row.id}>
              <td className="personal-ot-code"><strong>{row.requestCode}</strong></td>
              <td>{date(row.firstDate)}{row.firstDate !== row.lastDate && <> – {date(row.lastDate)}</>}</td>
              <td>{overtimeDuration(row.requestedSeconds)}</td><td>{overtimeDuration(row.approvedSeconds)}</td>
              <td>{overtimeDuration(row.confirmed ? row.confirmedSeconds : null)}
                {row.overdue > 0 && <small>{row.overdue} khoảng quá hạn</small>}
                {row.confirmed > 0 && row.confirmed < row.details && <small>{row.confirmed}/{row.details} khoảng</small>}</td>
              <td><OvertimeStatus value={row.status} label={states[row.status]} /></td>
              <td><div className="personal-ot-row-actions">
                <button type="button" className="text-button" aria-label={"Xem đơn " + row.requestCode} onClick={() => open({ id: row.id })}>Chi tiết</button>
                {row.canCancel && <button type="button" className="text-button" aria-label={"Hủy đơn " + row.requestCode}
                  onClick={() => open({ id: row.id, cancel: true })}>Hủy đơn</button>}
              </div></td>
            </tr>)}</tbody>
          </table>
        </TableScroll> : <EmptyState title="Không có đơn tăng ca phù hợp" description="Chọn tháng hoặc trạng thái khác để xem lịch sử." />)}
        {(!!data?.items.length || pages.length > 0) && <Pagination label="Phân trang đơn tăng ca"
          onPrevious={pages.length ? () => turn(pages.slice(0,-1)) : undefined}
          onNext={next != null ? () => turn([...pages,next]) : undefined}>
          {data?.items.length ? `${first}–${first+data.items.length-1} đơn` : `Trang ${pages.length+1}`}
        </Pagination>}
      </section>
      {selection?.id === 0 && write && <OvertimeRequestEditor ctx={ctx} />}
      {selection && selection.id > 0 && renderDetail(selection.id,ctx,write,!!selection.cancel)}
    </div>
  );
}

function Limits({ overview: { businessDate, policy, currentMonth, currentYear } }: { overview: Overview }) {
  const month = monthLabel(businessDate.slice(0,7));
  const year = businessDate.slice(0,4);
  const buckets = [
    { label:"Tháng " + month, usage:currentMonth, minutes:policy?.monthMinutes },
    { label:"Năm " + year, usage:currentYear, minutes:policy?.yearMinutes },
  ];
  return (
    <section className="panel ws-panel personal-ot-limits" aria-label="Hạn mức tăng ca">
      <h2>Hạn mức tăng ca</h2>
      <p>{policy ? `Chính sách ${policy.code} · Phiên ${policy.revision} · Ngày ${date(businessDate)}` :
        "Chưa xác định được chính sách áp dụng theo lịch hiện tại."}</p>
      <dl className="personal-ot-limit-grid">
        {buckets.map(({ label,usage,minutes }) => <div key={label}>
          <dt>{label}</dt>
          <dd><strong>{overtimeDuration(usage.confirmedSeconds)}</strong> đã xác nhận{minutes !== undefined && <> / {overtimeDuration(minutes*60)} hạn mức</>}</dd>
          <dd>{overtimeDuration(usage.committedSeconds)} đã đề nghị chờ duyệt hoặc đã duyệt</dd>
        </div>)}
      </dl>
      {policy && <p>Ngày thường {overtimeDuration(policy.normalDayMinutes*60)} · Ngày nghỉ {overtimeDuration(policy.dayOffMinutes*60)}
        {" · "}Ngày lễ {overtimeDuration(policy.holidayMinutes*60)} · Tuần {overtimeDuration(policy.weekMinutes*60)}
        {" · "}Kỳ công {overtimeDuration(policy.cycleMinutes*60)}</p>}
      <p>Khi gửi đơn, hệ thống kiểm tra số giờ đang chờ duyệt và đã duyệt theo hạn mức áp dụng cho từng ngày.</p>
    </section>
  );
}
