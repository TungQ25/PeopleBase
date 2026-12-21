import { useState } from "react";
import { Alert, Modal } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { organizationScope } from "../../routes/permissions";
import { field } from "../attendance/field";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { compensationUrl, employeeName, type EmployeeLabel } from "./assignmentData";
import { root } from "./model";
import { span, type Period } from "./period";

type PayrollPeriod = { id: number; code: string; displayName: string | null; startDate: string };
type Segment = Period & { assignmentId: number; monthlyRate: string; payableMinutes: number; amount: string };
type Preview = {
  startDate: string; endDate: string; workCreditPolicyId: number; workCreditPolicyVersion: number;
  standardMinutes: number | null; payableMinutes: number | null; amount: string | null;
  segments: Segment[]; blockers: string[];
};

const blockerLabels: Record<string,string> = {
  MISSING_FINALIZED_ATTENDANCE: "Thiếu dữ liệu chấm công đã chốt.",
  DUPLICATE_FINALIZED_ATTENDANCE: "Có nhiều nguồn chấm công đã chốt cho cùng ngày.",
  ATTENDANCE_SCHEDULE_MISMATCH: "Nguồn công đã chốt và lịch áp dụng chưa khớp.",
  UNRESOLVED_INCOMPLETE: "Còn ca công chưa đủ dữ liệu và chưa được xử lý.",
  WORK_CREDIT_DECISION_REQUIRED: "Ca đã chấp nhận thiếu dữ liệu cần quyết định quy đổi công hợp lệ.",
  INVALID_BASE_SALARY_SOURCE: "Thiếu mức lương cơ bản hoặc nguồn lương chưa hợp lệ trong giai đoạn áp dụng.",
  NO_PAYROLL_PARTICIPATION: "Nhân viên không thuộc đối tượng tính lương trong kỳ này.",
  PAYROLL_CALCULATION_BLOCKING: "Chưa xác định được căn cứ phút công hợp lệ cho kỳ này.",
  MISSING_PLAN_ASSIGNMENT: "Thiếu phân bổ kế hoạch lương.",
  MISSING_PRIMARY_CONTRACT: "Thiếu hợp đồng chính có hiệu lực.",
  INACTIVE_POLICY_REVIEW: "Cần xử lý theo chính sách tạm ngừng làm việc.",
  LEAVE_CONFLICT_OR_HISTORY: "Nguồn nghỉ và chấm công xung đột hoặc thiếu lịch sử duyệt.",
  COMPENSATORY_LEDGER_MISSING: "Thiếu giao dịch nghỉ bù hợp lệ.",
};

const minutes = (value: number) => value.toLocaleString("vi-VN");
const vnd = (value: string) => BigInt(value).toLocaleString("vi-VN") + " ₫";

export function SalaryPreview({ employee, close }: { employee: EmployeeLabel; close: () => void }) {
  const { can } = useAuth();
  const pickPeriod = can("payroll.view", organizationScope);
  const periods = useData<PayrollPeriod[]>(pickPeriod ? root + "periods" : null);
  const [submitted, run] = useState<{ id: string; request: number }>();
  const [invalid, clear] = useState(false);
  const { data, state } = useData<Preview>(submitted
    ? compensationUrl + "salary-preview?" + new URLSearchParams({
      employeeId: String(employee.id), periodId: submitted.id,
    }) : null, submitted?.request);
  return <Modal title="Xem thử lương theo giai đoạn" description={employeeName(employee)}
    containerClassName="pp-catalog-dialog pp-assignment-dialog" onClose={close}>
    <div className="am-detail">
      <form className="pp-preview-controls" onChange={() => { run(undefined); clear(false); }} onSubmit={(event) => {
        event.preventDefault();
        const id = field(new FormData(event.currentTarget), "period");
        if (!Number.isSafeInteger(Number(id)) || Number(id) < 1) { clear(true); return; }
        run((previous) => ({ id, request: (previous?.request ?? 0) + 1 }));
      }}>
        <label>{pickPeriod ? "Kỳ lương" : "ID kỳ lương"}
          {pickPeriod ? <select required name="period" defaultValue="" disabled={!periods.data?.length}>
            <option value="">Chọn kỳ lương</option>
            {periods.data?.map((period) => <option key={period.id} value={period.id}>
              {period.displayName || period.code} · {date(period.startDate).slice(3)}
            </option>)}
          </select> : <input required name="period" type="number" min="1" max={Number.MAX_SAFE_INTEGER} />}
        </label>
        <button type="submit" className="button button-primary" disabled={pickPeriod && !periods.data?.length}>Xem thử</button>
      </form>
      {periods.state}
      {periods.data?.length === 0 && <Alert type="info">Chưa có kỳ lương để xem thử.</Alert>}
      {invalid && <Alert>ID kỳ lương không hợp lệ.</Alert>}
      {state}
      {data && <PreviewResult data={data} />}
      <p className="pp-note">Dùng mức lương có hiệu lực và nguồn công đã chốt để tính thử. Kết quả chỉ gồm lương cơ bản và không ghi vào bảng lương.</p>
      <div className="ws-tools"><button type="button" className="button button-secondary" data-cancel onClick={close}>Đóng</button></div>
    </div>
  </Modal>;
}

function PreviewResult({ data }: { data: Preview }) {
  return <>
    <dl className="pp-preview-facts pp-preview-summary pp-box">
      <div><dt>Khoảng kỳ lương</dt><dd>{date(data.startDate)} – {date(data.endDate)}</dd></div>
      <div><dt>Quy đổi công áp dụng</dt><dd>Phiên {data.workCreditPolicyVersion} · #{data.workCreditPolicyId}</dd></div>
      <div><dt>Phút công chuẩn toàn kỳ (SWM)</dt><dd>{data.standardMinutes == null ? "Chưa xác định" : minutes(data.standardMinutes)}</dd></div>
      <div><dt>Phút tính lương (PWM)</dt><dd>{data.payableMinutes == null ? "Chưa xác định" : minutes(data.payableMinutes)}</dd></div>
    </dl>
    {data.amount == null ? <Alert type="warning">
      <strong>Chưa đủ căn cứ xem thử lương cơ bản</strong>
      <ul>{data.blockers.map((blocker) => <li key={blocker}>{blockerLabels[blocker] ?? blocker}</li>)}</ul>
    </Alert> : <>
      <ul className="pp-preview-segments" aria-label="Lương cơ bản theo giai đoạn">
        {data.segments.map((row) => <li key={row.assignmentId + ":" + row.effectiveFrom}>
          <strong>{span(row)}</strong><small>Phân bổ #{row.assignmentId}</small>
          <dl className="pp-preview-facts">
            <div><dt>Lương tháng</dt><dd>{vnd(row.monthlyRate)}</dd></div>
            <div><dt>Phút tính lương</dt><dd>{minutes(row.payableMinutes)}</dd></div>
            <div><dt>Thành tiền</dt><dd>{vnd(row.amount)}</dd></div>
          </dl>
        </li>)}
      </ul>
      <dl className="pp-box pp-preview-total"><div><dt>Lương cơ bản xem thử</dt><dd>{vnd(data.amount)}</dd></div></dl>
      <p className="pp-note">Tổng của từng mức lương tháng × phút tính lương, chia cho SWM toàn kỳ. Làm tròn tổng đến VND theo HALF_UP và phân bổ phần làm tròn giữa các giai đoạn.</p>
    </>}
  </>;
}
