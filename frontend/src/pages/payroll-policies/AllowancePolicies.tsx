import { useState } from "react";
import { Alert, Modal, TableScroll } from "../../components/Common";
import { field } from "../attendance/field";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { AssignmentEmployee } from "./AssignmentEditor";
import { assignmentRate, compensationUrl } from "./assignmentData";
import { methods, names, root } from "./model";
import { span, type Period } from "./period";

const policies = {
  MEAL_ALLOWANCE: { basis: "PER_ATTENDED_DAY", units: "Suất ăn", rule: "Lịch toàn thời gian, trên 240 phút làm việc thông thường đã chốt. Tối đa một suất mỗi ngày. Loại trừ bán thời gian, nghỉ phép, giờ nghỉ giữa ca và tăng ca." },
  TRANSPORT_ALLOWANCE: { basis: "PER_ATTENDED_DAY", units: "Ngày đi làm đủ điều kiện", rule: "Mỗi ngày đi làm thực tế đã chốt tính một lần. Đi muộn hoặc về sớm vẫn xét thời gian làm thực tế." },
  PHONE_ALLOWANCE: { basis: "FIXED_MONTHLY", units: "Ngày lịch đủ điều kiện", rule: "Mức tháng × ngày lịch đủ điều kiện / số ngày lịch của tháng. Áp dụng theo hiệu lực và thời gian tham gia kỳ lương." },
  POSITION_ALLOWANCE: { basis: "EFFECTIVE_DATED_PRORATE", units: "Phút tính lương", rule: "Mức tháng × phút tính lương / phút công chuẩn toàn kỳ. Mức hưởng theo quyết định có hiệu lực." },
} as const;
type Allowance = keyof typeof policies;
const codes = Object.keys(policies) as Allowance[];
type PayrollPeriod = { id: number; code: string; displayName: string | null; startDate: string };
type Assignment = Period & { assignmentId: number; decisionAssetId: number; rate: string; units: number; amount: string };
type Preview = {
  componentCode: Allowance; startDate: string; endDate: string; workCreditPolicyId: number; workCreditPolicyVersion: number;
  divisor: number | null; units: number | null; amount: string | null; assignments: Assignment[]; blockers: string[];
};
const blockers: Record<string, string> = {
  NO_EFFECTIVE_ALLOWANCE: "Chưa có mức phụ cấp áp dụng trong kỳ này.",
  INVALID_ALLOWANCE_SOURCE: "Mức phụ cấp, hợp đồng hoặc chứng từ quyết định chưa hợp lệ.",
  NO_PAYROLL_PARTICIPATION: "Nhân viên không thuộc đối tượng tính lương trong kỳ này.",
  MISSING_FINALIZED_ATTENDANCE: "Thiếu dữ liệu chấm công đã chốt.",
  DUPLICATE_FINALIZED_ATTENDANCE: "Có nhiều nguồn công đã chốt cho cùng ngày.",
  ATTENDANCE_SCHEDULE_MISMATCH: "Nguồn công và lịch áp dụng chưa khớp.",
  MISSING_PLAN_ASSIGNMENT: "Thiếu phân bổ kế hoạch lương.",
  MISSING_PRIMARY_CONTRACT: "Thiếu hợp đồng chính có hiệu lực.",
  INACTIVE_POLICY_REVIEW: "Cần xác định quyền lợi khi tạm ngừng làm việc.",
  UNRESOLVED_INCOMPLETE: "Còn ca công thiếu dữ liệu chưa xử lý.",
  WORK_CREDIT_DECISION_REQUIRED: "Cần quyết định quy đổi cho ca công đã chấp nhận thiếu dữ liệu.",
  MEAL_FULL_TIME_CONFIGURATION_REQUIRED: "Cần phân loại lịch đủ điều kiện ăn ca cho phiên quy đổi công này.",
  MEAL_PART_TIME_EXCLUDED: "Nhân viên bán thời gian không hưởng phụ cấp ăn ca.",
  PAYROLL_CALCULATION_BLOCKING: "Chưa xác định được phút công chuẩn toàn kỳ.",
  LEAVE_CONFLICT_OR_HISTORY: "Nguồn nghỉ và chấm công xung đột hoặc thiếu lịch sử duyệt.",
};
const count = (value: number) => value.toLocaleString("vi-VN");
const money = (value: string) => BigInt(value).toLocaleString("vi-VN") + " ₫";

export function AllowancePolicies({ canPreview, pickPeriod }: { canPreview: boolean; pickPeriod: boolean }) {
  const [open, show] = useState(false);
  return <section className="pp-catalog" aria-label="Chính sách phụ cấp">
    <h2>Chính sách phụ cấp</h2>
    <div className="panel pp-catalog-table">
      <TableScroll label="Căn cứ tính phụ cấp">
        <table>
          <thead><tr>{["Khoản phụ cấp", "Cơ sở tính", "Điều kiện", "Mức hưởng"].map((label) =>
            <th key={label} scope="col">{label}</th>)}</tr></thead>
          <tbody>{codes.map((code) => <tr key={code}>
            <th scope="row">{names[code]}</th>
            <td>{methods[policies[code].basis]}</td>
            <td>{policies[code].rule}</td>
            <td>Theo phân bổ có hiệu lực</td>
          </tr>)}</tbody>
        </table>
      </TableScroll>
    </div>
    <Alert type="info">Mức hưởng lấy từ quyết định đã lưu theo từng nhân viên và thời gian áp dụng.</Alert>
    {canPreview && <div><button type="button" className="button button-primary" onClick={() => show(true)}>
      Xem thử phụ cấp
    </button></div>}
    <Alert type="info">Tra cứu số tiền cần quyền xem thu nhập và quyền xem công trong phạm vi nhân viên của cả kỳ.</Alert>
    {open && canPreview && <AllowancePreview pickPeriod={pickPeriod} close={() => show(false)} />}
  </section>;
}

function AllowancePreview({ pickPeriod, close }: { pickPeriod: boolean; close: () => void }) {
  const periods = useData<PayrollPeriod[]>(pickPeriod ? root + "periods" : null);
  const [submitted, run] = useState<{ params: URLSearchParams; revision: number }>();
  const [component, choose] = useState<Allowance>("MEAL_ALLOWANCE");
  const { data, state } = useData<Preview>(submitted ? compensationUrl + "allowance-preview?" + submitted.params : null,
    submitted?.revision);
  return <Modal title="Xem thử phụ cấp" description="Tính theo nguồn của kỳ đã chọn. Kết quả chỉ để xem thử."
    containerClassName="pp-catalog-dialog pp-assignment-dialog" onClose={close}>
    <div className="am-detail">
      <form className="pp-allowance-form" onChange={() => run(undefined)} onSubmit={(event) => {
        event.preventDefault();
        const form = new FormData(event.currentTarget);
        const params = new URLSearchParams({
          employeeId: field(form, "employee"), periodId: field(form, "period"), componentCode: component,
        });
        run((previous) => ({ params, revision: (previous?.revision ?? 0) + 1 }));
      }}>
        <AssignmentEmployee />
        <div className="pp-assignment-form-grid">
          <label>{pickPeriod ? "Kỳ lương" : "ID kỳ lương"}
            {pickPeriod ? <select required name="period" defaultValue="" disabled={!periods.data?.length}>
              <option value="">Chọn kỳ lương</option>
              {periods.data?.map((period) => <option key={period.id} value={period.id}>
                {period.displayName || period.code} · {date(period.startDate).slice(3)}
              </option>)}
            </select> : <input required name="period" type="number" min="1" max={Number.MAX_SAFE_INTEGER} />}
          </label>
          <label>Khoản phụ cấp<select value={component} onChange={(event) => choose(event.target.value as Allowance)}>
            {codes.map((code) => <option key={code} value={code}>{names[code]}</option>)}
          </select></label>
        </div>
        {periods.state}
        {periods.data?.length === 0 && <Alert type="info">Chưa có kỳ lương để xem thử.</Alert>}
        {component === "MEAL_ALLOWANCE" && <dl className="pp-preview-facts pp-preview-summary pp-box" aria-label="Ngưỡng ăn ca">
          <div><dt>240 phút</dt><dd>0 suất</dd></div>
          <div><dt>241 phút</dt><dd>1 suất nếu đủ điều kiện</dd></div>
        </dl>}
        <div><button type="submit" className="button button-primary" disabled={pickPeriod && !periods.data?.length}>Xem thử</button></div>
      </form>
      {state}
      {data && <AllowanceResult data={data} />}
      <div className="ws-tools"><button type="button" className="button button-secondary" data-cancel onClick={close}>Đóng</button></div>
    </div>
  </Modal>;
}

function AllowanceResult({ data }: { data: Preview }) {
  const code = data.componentCode;
  const { units } = policies[code];
  const divisor = code === "PHONE_ALLOWANCE" ? "Số ngày của tháng" : "Phút công chuẩn toàn kỳ";
  return <>
    <dl className="pp-preview-facts pp-preview-summary pp-box">
      <div><dt>Khoảng kỳ lương</dt><dd>{date(data.startDate)} – {date(data.endDate)}</dd></div>
      <div><dt>Phiên quy đổi công của kỳ</dt><dd>Phiên {data.workCreditPolicyVersion} · #{data.workCreditPolicyId}</dd></div>
      {data.units !== null && <div><dt>{units}</dt><dd>{count(data.units)}</dd></div>}
      {data.divisor !== null && (code === "PHONE_ALLOWANCE" || code === "POSITION_ALLOWANCE") &&
        <div><dt>{divisor}</dt><dd>{count(data.divisor)}</dd></div>}
    </dl>
    {data.amount === null ? <Alert type="warning">
      <strong>Chưa có kết quả xem thử</strong>
      <ul>{data.blockers.map((reason) => <li key={reason}>{blockers[reason] ?? reason}</li>)}</ul>
    </Alert> : <>
      <ul className="pp-preview-segments" aria-label="Mức hưởng áp dụng">
        {data.assignments.map((row) => <li key={row.assignmentId}>
          <strong>{span(row)}</strong><small>Phân bổ #{row.assignmentId} · Quyết định #{row.decisionAssetId}</small>
          <dl className="pp-preview-facts">
            <div><dt>Mức đã ghi</dt><dd>{assignmentRate(row.rate, code)}</dd></div>
            <div><dt>{units}</dt><dd>{count(row.units)}</dd></div>
            <div><dt>Thành tiền</dt><dd>{money(row.amount)}</dd></div>
          </dl>
        </li>)}
      </ul>
      <dl className="pp-box pp-preview-total"><div><dt>Phụ cấp xem thử</dt><dd>{money(data.amount)}</dd></div></dl>
    </>}
  </>;
}
