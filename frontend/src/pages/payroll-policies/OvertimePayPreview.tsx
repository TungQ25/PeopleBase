import { useState } from "react";
import { Alert, Modal, TableScroll } from "../../components/Common";
import { field } from "../attendance/field";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { dayLabels } from "../overtime/model";
import { AssignmentEmployee } from "./AssignmentEditor";
import { names, root } from "./model";

type Period = { id: number; code: string; displayName: string | null; startDate: string };
type Entry = {
  requestId: number; requestStatus: string; detailId: number; workDate: string; dayContext: string;
  overtimePolicyId: number; policyRevision: number | null; windowId: number | null; confirmationVersion: number | null;
  approvedSeconds: string; confirmedSeconds: string | null; outcome: string | null;
  multiplier: string | null; status: string; amount: string | null; blockers: string[];
};
type Preview = {
  startDate: string; endDate: string; basisId: number; basisVersion: number; componentCodes: string[];
  actualSeconds: string | null; earnedAmount: string | null; hourlyRate: string | null; amount: string | null;
  rows: Entry[]; blockers: string[];
};
const reasons: Record<string,string> = {
  OT_NO_ELIGIBLE_PAID_SOURCE: "Kỳ này chưa có khoảng tăng ca đủ điều kiện hưởng tiền.",
  OT_ACTUAL_HOURS_ZERO: "Tháng này không có giờ làm việc thông thường thực tế để tính đơn giá.",
  OT_ACTUAL_HOURS_UNRESOLVED: "Giờ làm việc thực tế còn thiếu căn cứ.",
  OT_BASIS_COMPONENT_MISSING: "Thiếu mức hưởng cho các khoản làm căn cứ.",
  MISSING_FINALIZED_ATTENDANCE: "Thiếu dữ liệu chấm công đã chốt.",
  MISSING_OR_OVERLAP_SALARY: "Thiếu hoặc chồng mức lương có hiệu lực.",
  ATTENDANCE_SCHEDULE_MISMATCH: "Nguồn công đã chốt chưa khớp lịch áp dụng.",
  OT_POLICY_NOT_EFFECTIVE: "Phiên chính sách tăng ca không có hiệu lực tại ngày làm thêm.",
  OT_INVALID_MULTIPLIER: "Thiếu hệ số trả tiền hợp lệ.",
  OT_ALREADY_CLAIMED: "Khoảng tăng ca đã được sử dụng làm nguồn lương.",
  OT_CLAIM_SOURCE_CHANGED: "Nguồn đã sử dụng thay đổi, cần đối soát.",
  OT_PAID_POSTING_MISSING: "Thiếu ghi nhận nguồn trả tiền.",
  OT_PAID_POSTING_REVERSED: "Nguồn trả tiền đã được đảo.",
  OT_PENDING_CONFIRMATION: "Thiếu xác nhận tăng ca.",
  OT_STALE_CALCULATION: "Kết quả xác nhận cần đối chiếu lại với nguồn công hiện hành.",
  OT_BLOCKED_SOURCE: "Nguồn tăng ca đang có vướng mắc.",
};
const outcomes: Record<string,string> = {
  PAID: "Hưởng tiền OT", COMPENSATORY_LEAVE: "Nghỉ bù", CONFIRMED_NO_OVERTIME: "Xác nhận không có OT",
};
const requestStatuses: Record<string,string> = { APPROVED: "Đã duyệt", COMPLETED: "Hoàn tất" };
const money = (value: string | null) => value == null ? "Chưa xác định" : BigInt(value).toLocaleString("vi-VN") + " ₫";

function duration(value: string | null) {
  if (value == null) return "Chưa xác định";
  const seconds = Number(value);
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor(seconds / 60) % 60;
  const rest = seconds % 60;
  return [hours && hours + " giờ", (minutes || seconds === 0) && minutes + " phút",
    rest && rest.toLocaleString("vi-VN", { maximumFractionDigits: 6 }) + " giây"].filter(Boolean).join(" ");
}

export function OvertimePayPreview({ pickPeriod, close }: { pickPeriod: boolean; close: () => void }) {
  const periods = useData<Period[]>(pickPeriod ? root + "periods" : null);
  const [query, run] = useState<{ path: string; revision: number }>();
  const { data, state } = useData<Preview>(query?.path ?? null, query?.revision);
  return <Modal title="Xem thử tiền OT" description="Theo kỳ lương và nhân viên. Kết quả chỉ để xem thử."
    containerClassName="pp-catalog-dialog pp-assignment-dialog" onClose={close}>
    <div className="am-detail">
      <form className="pp-allowance-form" onChange={() => run(undefined)} onSubmit={(event) => {
        event.preventDefault();
        const input = new FormData(event.currentTarget);
        const path = root + "periods/" + Number(field(input, "period")) + "/employees/" +
          Number(field(input, "employee")) + "/overtime-sources/pay-preview";
        run((previous) => ({ path, revision: (previous?.revision ?? 0) + 1 }));
      }}>
        <AssignmentEmployee />
        <div className="pp-preview-controls">
          <label>{pickPeriod ? "Kỳ lương" : "ID kỳ lương"}
            {pickPeriod ? <select name="period" required defaultValue="" disabled={!periods.data?.length}>
              <option value="">Chọn kỳ lương</option>
              {periods.data?.map((r) => <option key={r.id} value={r.id}>{r.displayName || r.code} · {date(r.startDate).slice(3)}</option>)}
            </select> : <input name="period" type="number" min="1" max={Number.MAX_SAFE_INTEGER} required />}
          </label>
          <button type="submit" className="button button-primary" disabled={pickPeriod && !periods.data?.length}>Xem thử</button>
        </div>
        {periods.state}
        {periods.data?.length === 0 && <Alert type="info">Chưa có kỳ lương để xem thử.</Alert>}
      </form>
      {state}
      {data && <PayResult data={data} />}
      <div className="ws-tools"><button type="button" className="button button-secondary" data-cancel onClick={close}>Đóng</button></div>
    </div>
  </Modal>;
}

function PayResult({ data }: { data: Preview }) {
  return <>
    <dl className="pp-box pp-preview-facts pp-preview-summary">
      <div><dt>Khoảng kỳ lương</dt><dd>{date(data.startDate)} – {date(data.endDate)}</dd></div>
      <div><dt>Căn cứ OT</dt><dd>Phiên {data.basisVersion} · #{data.basisId}<br />
        {data.componentCodes.map((code) => names[code] ?? code).join(", ")}</dd></div>
      <div><dt>Thu nhập đủ điều kiện</dt><dd>{money(data.earnedAmount)}</dd></div>
      <div><dt>Giờ làm việc thông thường thực tế</dt><dd>{duration(data.actualSeconds)}</dd></div>
      <div><dt>Đơn giá giờ</dt><dd>{money(data.hourlyRate)}{data.hourlyRate !== null && " / giờ"}</dd></div>
    </dl>
    {!!data.rows.length && <TableScroll label="Nguồn tăng ca theo ngày">
      <table className="pp-ot-source-table">
        <thead><tr>{["Nguồn / Ngày", "Đã duyệt / Xác nhận", "Kết quả / Hệ số", "Tiền xem thử"].map((header) =>
          <th key={header} scope="col">{header}</th>)}</tr></thead>
        <tbody>{data.rows.map((row) => <tr key={row.detailId}>
          <td>Đơn #{row.requestId} · {requestStatuses[row.requestStatus] ?? row.requestStatus}
            <small>{date(row.workDate)} · {dayLabels[row.dayContext] ?? row.dayContext}</small>
            <small>Khoảng #{row.detailId}{row.confirmationVersion != null && " · Xác nhận v" + row.confirmationVersion}</small>
          </td>
          <td>{duration(row.approvedSeconds)}<small>{duration(row.confirmedSeconds)}</small></td>
          <td>{row.outcome ? outcomes[row.outcome] ?? row.outcome : "Chưa xác nhận"}
            {row.multiplier && <small>×{row.multiplier}</small>}
            {row.windowId != null && <small>Chính sách #{row.overtimePolicyId}{row.policyRevision != null && " v" + row.policyRevision}
              {" · Khung #" + row.windowId}</small>}
            {!!row.blockers.length && <small>{row.blockers.map((reason) => reasons[reason] ?? reason).join(" · ")}</small>}
          </td>
          <td>{row.amount != null ? money(row.amount) : row.status === "EXCLUDED" ? "Ngoài phạm vi tính" : "—"}</td>
        </tr>)}</tbody>
      </table>
    </TableScroll>}
    {data.amount == null ? <Alert type="warning">
      <strong>Chưa có kết quả xem thử tiền OT</strong>
      <ul>{data.blockers.map((reason) => <li key={reason}>{reasons[reason] ?? reason}</li>)}</ul>
    </Alert> : <dl className="pp-box pp-preview-total"><div><dt>Tiền OT xem thử</dt><dd>{money(data.amount)}</dd></div></dl>}
  </>;
}
