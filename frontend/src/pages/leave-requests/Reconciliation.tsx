import { useState } from "react";
import { Link } from "react-router-dom";
import { TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { canViewPeriods } from "../../routes/permissions";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { days } from "../leave-balances/annualData";
import { date } from "../my-attendance/format";
import { post, useData } from "../my-attendance/data";
import { leaveYearLabel, path, statuses, units, type Context, type Details, type Shift } from "./data";
import { canCorrect } from "./rules";

type Slot = Shift & {
  revision: number;
  correctionId: number | null;
  blockers: string[];
  correctable: boolean;
  periodId: number | null;
  periodState: string | null;
  attendanceStatus: string | null;
};
export type CorrectionSource = Slot & { businessDate: string };
type Info = { businessDate: string; actualJoinDate: string | null; terminationDate: string | null; slots: Slot[] };
const blockers: Record<string, string> = {
  EMPLOYMENT_CONTEXT_INVALID: "Cần xác minh ngày vào làm",
  AFTER_TERMINATION: "Sau ngày nghỉ việc",
  AFTER_APPROVED_LWD: "Sau ngày làm việc cuối",
  TEMPORARILY_INACTIVE: "Tạm nghỉ",
  SCHEDULE_SOURCE_REQUIRES_RECONCILIATION: "Lịch đã hiệu chỉnh, cần đối soát",
  DOWNSTREAM_CORRECTION_REQUIRED: "Đã dùng trong lương hoặc KPI",
  ATTENDANCE_REOPEN_REQUIRED: "Cần mở lại kỳ công",
  LINKED_RESULT_REQUIRES_REVIEW: "Đã có dữ liệu liên kết cần đối soát",
};
const periodStates: Record<string,string> = { OPEN: "Đang mở", REVIEWING: "Đang rà soát", FINALIZED: "Đã chốt" };
const attendanceStates: Record<string,string> = { ATTENDED: "Có công", INCOMPLETE: "Thiếu công", ABSENT: "Vắng",
  EXCUSED_LEAVE: "Nghỉ đã duyệt", NOT_REQUIRED: "Không yêu cầu chấm công" };

export function Check({ ctx, data, allow, select }: {
  ctx: Context;
  data: Details;
  allow: boolean;
  select: (source: CorrectionSource) => void;
}) {
  const [show, set] = useState(false);
  const { can, account } = useAuth();
  const { state, data: info } = useData<Info>(show ? path(ctx.employee) + "/" + data.request.id + "/reconciliation" : null,ctx.revision);
  const effective = new Set(data.effectiveShifts.map((shift) => shift.scheduledShiftId));
  const annual = can("leave.administer_balance",["ORGANIZATION"]);
  const comp = can("leave.view_compensatory",["ORGANIZATION"]);
  return (
    <section className="personal-leave-detail-section" aria-label="Đối soát quỹ phép với công">
      <div className="ws-tools"><button type="button" className="button button-secondary" aria-expanded={show}
        onClick={() => set(!show)}>{show ? "Ẩn đối soát" : "Đối soát quỹ phép với công"}</button></div>
      {state}
      {info && <>
        <h3>Đối soát theo ca</h3>
        <p>Ngày nghiệp vụ {date(info.businessDate)} · Vào làm {date(info.actualJoinDate)} · Nghỉ việc {date(info.terminationDate)}</p>
        {info.slots.length ? <TableScroll label="Nguồn công theo ca nghỉ">
          <table className="leave-reconciliation-table">
            <thead><tr><th scope="col">Ca nghỉ</th><th scope="col">Kỳ công</th><th scope="col">Kết quả công</th><th scope="col">Điều kiện xử lý</th></tr></thead>
            <tbody>{info.slots.map((slot) => <tr key={slot.scheduledShiftId}>
              <td>{date(slot.date)} · {units[slot.unit]}<small>Ca #{slot.scheduledShiftId} · Phiên {slot.revision}</small></td>
              <td>{slot.periodId ? <>#{slot.periodId} · {periodStates[slot.periodState ?? ""] ?? slot.periodState}</> : "—"}</td>
              <td>{slot.attendanceStatus ? attendanceStates[slot.attendanceStatus] ?? slot.attendanceStatus : "—"}</td>
              <td>{slot.blockers.length ? slot.blockers.map((code) => <p key={code}>{blockers[code] ?? code}</p>) : <p>Chưa có cảnh báo từ nguồn.</p>}
                {allow && slot.correctable && effective.has(slot.scheduledShiftId) &&
                  canCorrect(data.request.status,slot.date,info.businessDate,slot.blockers,data.steps.length) &&
                  <button type="button" className="text-button" onClick={() => select({ ...slot,businessDate:info.businessDate })}>Hiệu chỉnh ca</button>}
              </td>
            </tr>)}</tbody>
          </table>
        </TableScroll> : <p>Không có ca hiện hành để đối soát.</p>}
        {data.requestBalances.length > 0 && <dl className="personal-leave-facts">
          {data.requestBalances.map((balance) => <div key={balance.yearStart}><dt>{leaveYearLabel(balance)}</dt>
            <dd>{days(balance.used)} đã dùng · {days(balance.pending)} giữ chỗ · {days(balance.available)} khả dụng</dd></div>)}
        </dl>}
        {data.request.leaveType === "UNPAID_LEAVE" && <p>Nghỉ không lương không phát sinh bút toán quỹ.</p>}
        {allow && <p>Chỉ hiệu chỉnh từng ca đã bắt đầu. Máy chủ kiểm lại nguồn công, kỳ đã chốt và quỹ liên quan.</p>}
        <div className="ws-tools">
          {(annual || comp) && <Link className="button button-secondary" to={"/leave-balances?tab=" + (data.request.leaveType === "COMPENSATORY_LEAVE" && comp || !annual ? "compensatory" : "annual")}>
            Mở quỹ phép (UI-23)
          </Link>}
          {canViewPeriods(account?.grants) && <Link className="button button-secondary" to="/work-schedules?tab=periods">Mở kỳ công (UI-21)</Link>}
        </div>
      </>}
    </section>
  );
}

export function Correction({ ctx, data, source, close }: { ctx: Context; data: Details; source: CorrectionSource; close: () => void }) {
  const last = data.corrections.at(-1)?.revision ?? 0;
  const r = data.request;
  return (
    <Command title="Hiệu chỉnh lịch sử nghỉ" close={close} done={ctx.done} containerClassName="management-leave-dialog leave-review-dialog"
      cancelLabel="Quay lại" submitLabel="Ghi hiệu chỉnh"
      submit={async (form,requestKey,reason) => {
        const replacement = { date: field(form,"date"), unit:field(form,"unit") };
        if (replacement.date === source.date && replacement.unit === source.unit) throw new Error("Cần chọn ca khác ca đang có hiệu lực.");
        if (replacement.date > source.businessDate) throw new Error("Ngày thay thế phải là ngày nghiệp vụ hiện tại hoặc trước đó.");
        const receipt = await post<{ revision: number }>(path(ctx.employee) + "/" + r.id + "/corrections",{
          requestKey, expectedRevision:last, sourceShiftId:source.scheduledShiftId, replacement,
          evidenceAssetId:Number(field(form,"asset")), reason,
        });
        return "Đã ghi hiệu chỉnh phiên " + receipt.revision + " cho đơn " + r.requestCode + ".";
      }}
      afterReason={<p>Hiệu chỉnh tạo phiên mới và lưu ca gốc. Kỳ công đã chốt và nguồn phụ thuộc phải được xử lý theo quy trình đối soát.</p>}
    >
      <dl className="personal-leave-facts">
        <div><dt>Đơn nghỉ</dt><dd>{r.requestCode} · {statuses[r.status]}</dd></div>
        <div><dt>Nhân viên</dt><dd>{ctx.employeeLabel ?? "Nhân viên #" + ctx.employee}</dd></div>
        <div><dt>Ca hiệu lực cần sửa</dt><dd>{date(source.date)} · {units[source.unit]} · #{source.scheduledShiftId}</dd></div>
        <div><dt>Phiên đã ghi</dt><dd>{last}{last>0 && " · " + timestamp(data.corrections.at(-1)!.recordedAt,data.timezone)}</dd></div>
        {source.periodId && <div><dt>Kỳ công</dt><dd>#{source.periodId} · {periodStates[source.periodState ?? ""] ?? source.periodState}</dd></div>}
      </dl>
      <label>Ngày thay thế<DateTimeField name="date" required /></label>
      <label>Ca thay thế<select name="unit">
        <option value="MORNING_SHIFT">Ca sáng</option><option value="AFTERNOON_SHIFT">Ca chiều</option>
      </select></label>
      <label>ID minh chứng đã lưu<input type="number" name="asset" required min="1" max={Number.MAX_SAFE_INTEGER} /></label>
    </Command>
  );
}
