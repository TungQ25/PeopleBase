import { useId, useState } from "react";
import { Link } from "react-router-dom";
import { Alert, EmptyState, Pagination, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post, useData } from "../my-attendance/data";
import { date, time } from "../my-attendance/format";
import { overtimeDuration, types } from "./model";
import { exactDuration, outcomesUrl, outcomeStatuses, type Outcome, type OutcomeRow } from "./outcomeData";

type OutcomePage = { month: string; items: OutcomeRow[]; nextBeforeId: number | null };
const employee = (row: OutcomeRow) => [row.employee.name,row.employee.code].filter(Boolean).join(" · ") || "Nhân viên #" + row.employee.id;

export function OutcomeDesk({ month, selected, select, revision, changed }: {
  month: string; selected?: number; select: (id?: number) => void; revision: number; changed: () => void;
}) {
  const [filters, filter] = useState({ month, search:"", type:"", status:"" });
  const [pages, move] = useState<number[]>([]);
  const id = useId();
  const params = new URLSearchParams({ limit:"15" });
  Object.entries(filters).forEach(([key,value]) => { if (value) params.set(key,value); });
  if (pages.length) params.set("beforeId",String(pages.at(-1)));
  const { data, state } = useData<OutcomePage>(outcomesUrl + "?" + params,revision);
  const current = selected ?? data?.items[0]?.detailId;
  return <>
    <form className="panel actual-ot-filters" onSubmit={(event) => {
      event.preventDefault();
      const form = new FormData(event.currentTarget);
      filter({ month:field(form,"month"),search:field(form,"search"),type:field(form,"type"),status:field(form,"status") });
      move([]);
      select(undefined);
    }}>
      <label>Tìm kết quả<input name="search" type="search" maxLength={150} placeholder="Mã đơn hoặc nhân viên" /></label>
      <label htmlFor={id}>Tháng<DateTimeField id={id} kind="month" name="month" required defaultValue={month} /></label>
      <div className="actual-ot-fields">
        <label>Hình thức<select name="type" aria-label="Hình thức">
          <option value="">Tất cả</option>
          {Object.entries(types).map(([key,label]) => <option key={key} value={key}>{label}</option>)}
        </select></label>
        <label>Trạng thái<select name="status" aria-label="Trạng thái kết quả">
          <option value="">Tất cả</option>
          {Object.entries(outcomeStatuses).map(([key,label]) => <option key={key} value={key}>{label}</option>)}
        </select></label>
      </div>
      <button className="button button-secondary" type="submit">Lọc kết quả</button>
    </form>
    {state}
    {data && (data.items.length ? <div className="panel management-ot-list">
      <TableScroll label="Kết quả hưởng tăng ca">
        <table>
          <thead><tr>{["Đơn / Ngày làm thêm","Hình thức","Đã xác nhận","Phiên nguồn","Trạng thái nguồn"].map((column) =>
            <th key={column} scope="col">{column}</th>)}</tr></thead>
          <tbody>{data.items.map((row) => <tr key={row.detailId}>
            <td><strong>{row.requestCode}</strong><small>{employee(row)} · {date(row.workDate)}</small></td>
            <td>{types[row.type]}</td><td>{overtimeDuration(row.confirmedSeconds)}</td>
            <td>{row.version == null ? "—" : "Phiên " + row.version}</td>
            <td><button type="button" className="text-button" aria-pressed={current === row.detailId}
              aria-label={`Xem kết quả khoảng #${row.detailId} · ${outcomeStatuses[row.status]}`}
              onClick={() => select(row.detailId)}>{outcomeStatuses[row.status]}</button></td>
          </tr>)}</tbody>
        </table>
      </TableScroll>
      <Pagination label="Phân trang kết quả hưởng" onPrevious={pages.length ? () => { move(pages.slice(0,-1)); select(undefined); } : undefined}
        onNext={data.nextBeforeId != null ? () => { move([...pages,data.nextBeforeId!]); select(undefined); } : undefined}>
        Trang {pages.length+1}
      </Pagination>
    </div> : <>
      <EmptyState title="Không có kết quả phù hợp" description="Chọn tháng hoặc thay đổi bộ lọc để tra các khoảng đã duyệt." />
      {!!pages.length && <Pagination label="Phân trang kết quả hưởng" onPrevious={() => move(pages.slice(0,-1))}>Trang {pages.length+1}</Pagination>}
    </>)}
    {current != null && <OutcomeDetail key={current} id={current} revision={revision} changed={changed} />}
  </>;
}

function Delta({ previous,current,delta }: { previous: string; current: string; delta: string }) {
  return <dl className="personal-ot-metrics actual-ot-overview">
    <div className="panel"><dt>Đã ghi theo nguồn</dt><dd>{previous}</dd></div>
    <div className="panel"><dt>Theo phiên hiện hành</dt><dd>{current}</dd></div>
    <div className="panel"><dt>Chênh lệch</dt><dd>{delta}</dd></div>
  </dl>;
}

function OutcomeDetail({ id, revision, changed }: { id: number; revision: number; changed: () => void }) {
  const result = useData<Outcome>(outcomesUrl + "/" + id,revision);
  const [correct, show] = useState(false);
  const [notice, notify] = useState("");
  const outcome = result.data;
  if (!outcome) return result.state;
  const { row, versions, payroll, leave, correctionTarget, correctionConfirmationIds } = outcome;
  return <section className="management-ot-detail" aria-label="Chi tiết kết quả hưởng">
    {notice && <Alert type="success" onClose={() => notify("")}>{notice}</Alert>}
    <div className="ws-tools overtime-policy-heading">
      <h2>Chênh lệch theo nguồn</h2>
      {correctionTarget && <button type="button" className="button button-secondary" onClick={() => show(true)}>Hiệu chỉnh hình thức hưởng</button>}
    </div>
    <div className="panel ws-panel management-ot-detail">
      <p>{row.requestCode} · {employee(row)} · {date(row.workDate)} · Khoảng #{row.detailId}</p>
      <p>Đã duyệt {time(outcome.approval.start)}–{time(outcome.approval.end)} · {types[outcome.approval.originalType]}
        {" · Quyết định #"+outcome.approval.decisionId} · Chính sách v{outcome.approval.policyRevision}</p>
    </div>
    {row.status === "PENDING" && <Alert type="info">Khoảng này chưa có phiên xác nhận hiện hành.</Alert>}
    {row.status === "BLOCKED" && <Alert type="warning">Kiểm tra ngoại lệ và căn cứ xác nhận trước khi xử lý kết quả hưởng.</Alert>}
    {payroll.map((link) => {
      const query = new URLSearchParams({ periodId:String(link.periodId),otEmployeeId:String(row.employee.id),
        otDetailId:String(row.detailId),tab:"ot" });
      const reconcile = new URLSearchParams(query);
      reconcile.set("tab","ot-reconcile");
      return <section className="panel ws-panel management-ot-detail" key={link.periodId}>
        <h2>Nguồn lương · {link.code}</h2>
        <p>{link.claimed ? "Nguồn thuộc lần tính đã duyệt" : link.referenceId != null ? "Có tham chiếu bản chụp kỳ lương"
          : link.reversalId ? "Đã đảo nguồn chuẩn bị" : link.grantId ? "Nguồn OT đã chuẩn bị cho kỳ lương" : "Chờ xử lý nguồn OT"}
          {link.referenceId != null && " · Tham chiếu #" + link.referenceId}</p>
        <Delta previous={overtimeDuration(link.sourceSeconds)} current={overtimeDuration(link.currentSeconds)}
          delta={link.deltaSeconds == null ? "—" : (link.deltaSeconds < 0 ? "−" : link.deltaSeconds > 0 ? "+" : "") + overtimeDuration(Math.abs(link.deltaSeconds))} />
        <div className="ws-tools">
          <Link className="button button-secondary" to={"/payroll?" + query}>Mở nguồn kỳ lương</Link>
          {link.referenceId != null && link.periodState !== "OPEN" &&
            <Link className="button button-secondary" to={"/payroll?" + reconcile}>Mở đối soát kỳ lương</Link>}
        </div>
      </section>;
    })}
    {leave && <section className="panel ws-panel management-ot-detail">
      <h2>Sổ nghỉ bù</h2>
      <Delta previous={exactDuration(leave.netSeconds)} current={exactDuration(leave.expectedSeconds)}
        delta={exactDuration(leave.deltaSeconds,true)} />
      <div><Link className="button button-secondary" to={"/leave-balances?" + new URLSearchParams({
        tab:"compensatory",employeeId:String(row.employee.id),confirmationId:String(leave.confirmationId),
      })}>{leave.canCredit ? "Mở ghi nhận nghỉ bù" : leave.canReconcile ? "Mở đối soát nghỉ bù" : "Mở sổ nghỉ bù"}</Link></div>
    </section>}
    {!leave && outcome.sourceHistory.some((event) => event.module === "LEAVE") && <div>
      <Link className="button button-secondary" to={"/leave-balances?" + new URLSearchParams({
        tab:"compensatory",employeeId:String(row.employee.id),
      })}>Mở lịch sử sổ nghỉ bù</Link>
    </div>}
    {!payroll.length && !leave && row.confirmationId != null && row.status !== "ZERO" &&
      <p>Chưa có nguồn liên kết trong phạm vi truy cập của bạn.</p>}
    <section className="panel ws-panel management-ot-detail management-ot-list">
      <h2>Lịch sử xác nhận</h2>
      {versions.length ? <TableScroll label="Lịch sử phiên hưởng tăng ca">
        <table>
          <thead><tr>{["Phiên xác nhận","Thực tế / Hình thức","Người ghi nhận / Thời điểm","Lý do và căn cứ"].map((column) =>
            <th key={column} scope="col">{column}</th>)}</tr></thead>
          <tbody>{versions.map((version) => <tr key={version.id}>
            <td>Phiên {version.version}<small>#{version.id} · {version.id === row.confirmationId ? "Hiện hành" : "Lịch sử"}</small></td>
            <td>{overtimeDuration(version.seconds)}<small>{types[version.type]}</small></td>
            <td>Tài khoản #{version.actorId}<small>{timestamp(version.at)}</small></td>
            <td>{version.reason}{version.adjustedEvidence && <small>Có minh chứng điều chỉnh</small>}
              {version.reopenedAt && <small>Đã rút hoặc thay thế {timestamp(version.reopenedAt)} · {version.reopenReason}</small>}</td>
          </tr>)}</tbody>
        </table>
      </TableScroll> : <p>Chưa có lịch sử xác nhận cho khoảng này.</p>}
    </section>
    {!!outcome.sourceHistory.length && <section className="panel ws-panel management-ot-detail management-ot-list">
      <h2>Lịch sử ghi nguồn và đối soát</h2>
      <TableScroll label="Lịch sử ghi nguồn và đối soát">
        <table>
          <thead><tr>{["Nguồn / Giao dịch","Chênh lệch đã ghi","Người thực hiện / Thời điểm","Lý do"].map((column) =>
            <th key={column} scope="col">{column}</th>)}</tr></thead>
          <tbody>{outcome.sourceHistory.map((event) => {
            const labels: Record<string,string> = { GRANT:"Chuẩn bị nguồn lương", REVERSAL:"Đảo nguồn lương",
              CREDIT:"Ghi nhận nghỉ bù", ADJUSTMENT:"Điều chỉnh nghỉ bù", ADJUSTMENT_REVERSAL:"Đảo điều chỉnh nghỉ bù" };
            return <tr key={event.module + event.id}>
              <td>{labels[event.operation] ?? event.operation} #{event.id}<small>Xác nhận #{event.confirmationId}
                {event.relatedId != null && " · Nguồn gốc #" + event.relatedId}</small></td>
              <td>{exactDuration(event.amountSeconds,true)}</td>
              <td>Tài khoản #{event.actorId}<small>{timestamp(event.at)}</small></td>
              <td>{event.reason}</td>
            </tr>;
          })}</tbody>
        </table>
      </TableScroll>
    </section>}
    {correct && correctionTarget && <Command title="Hiệu chỉnh hình thức hưởng" containerClassName="management-ot-dialog"
      close={() => show(false)} done={(text) => { notify(text); changed(); }} submitLabel="Hiệu chỉnh toàn đơn"
      submit={async (_,requestKey,reason) => {
        await post(`/api/overtime/employees/${row.employee.id}/requests/${row.requestId}/compensation`,{
          operation:"CORRECT_TYPE",requestKey,reason,confirmationIds:correctionConfirmationIds,targetType:correctionTarget,
        });
        return "Đã tạo phiên hưởng mới. Kiểm tra kết quả đối soát ở nguồn liên quan.";
      }}>
      <p>{row.requestCode} · {correctionConfirmationIds.length} khoảng · {types[row.type]} → {types[correctionTarget]}</p>
      <p>Hình thức mới áp dụng cho toàn đơn. Hệ thống giữ phiên cũ, khung đã duyệt và thời gian đã xác nhận.</p>
    </Command>}
  </section>;
}
