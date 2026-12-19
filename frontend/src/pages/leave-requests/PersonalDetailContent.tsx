import { Alert, TableScroll } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { days } from "../leave-balances/annualData";
import { compDuration } from "../leave-balances/compensatoryData";
import { date } from "../my-attendance/format";
import { leaveYearLabel, operations, statuses, stepLabels, types, units, type Details, type Shift } from "./data";

function ShiftTable({ title, shifts }: { title: string; shifts: Shift[] }) {
  return (
    <section className="personal-leave-detail-section" aria-label={title}>
      <h3>{title}</h3>
      <TableScroll label={title}>
        <table className="personal-leave-detail-table">
          <thead><tr><th scope="col">Ngày nghỉ</th><th scope="col">Ca nghỉ</th><th scope="col">Số ngày</th></tr></thead>
          <tbody>{shifts.map((shift) => (
            <tr key={shift.scheduledShiftId}>
              <td>{date(shift.date)}</td><td>{units[shift.unit]}</td><td>{days(shift.unit === "DAY" ? 1 : .5)}</td>
            </tr>
          ))}</tbody>
        </table>
      </TableScroll>
    </section>
  );
}

export function PersonalDetailContent({ data, creator, employee }: { data: Details; creator?: string | null; employee?: string }) {
  const request = data.request;
  const submitted = data.events.find((event) => event.workflowId === request.id && event.operation === "SUBMIT");
  const decisions = data.decisions.filter((decision) => decision.workflowId === request.id);
  const step = data.steps.find((item) => item.workflowId === request.id);
  const reserved = data.pendingDays == null ? data.pendingSeconds == null ? null : compDuration(data.pendingSeconds) : days(data.pendingDays);
  const originalDays = data.shifts.reduce((total,shift) => total + (shift.unit === "DAY" ? 1 : .5),0);
  return (
    <>
      <dl className="personal-leave-facts">
        <div><dt>Mã đơn</dt><dd>{request.requestCode}</dd></div>
        {employee && <div><dt>Nhân viên</dt><dd>{employee}</dd></div>}
        <div><dt>Loại nghỉ</dt><dd>{types[request.leaveType]}</dd></div>
        <div><dt>Trạng thái</dt><dd>{statuses[request.status]}</dd></div>
        <div><dt>{employee && !data.createdByMe ? "Thời điểm tạo" : "Người tạo / thời điểm"}</dt>
          <dd>{data.createdByMe ? (creator ?? "Bạn") + " · " : employee ? "" : "Người tạo hộ · "}{timestamp(data.createdAt,data.timezone)}</dd></div>
        <div><dt>Số ngày đề nghị</dt><dd>{days(originalDays)}</dd></div>
        {reserved !== null && <div><dt>Đang giữ chỗ</dt><dd>{reserved}</dd></div>}
        <div><dt>Lý do nghỉ</dt><dd>{data.reason}</dd></div>
      </dl>
      <ShiftTable title="Ca đăng ký" shifts={data.shifts} />
      {data.corrections.length > 0 && data.effectiveShifts.length > 0 && (
        <ShiftTable title="Ca có hiệu lực sau hiệu chỉnh" shifts={data.effectiveShifts} />
      )}
      {employee && data.requestBalances?.map((balance) => (
        <section key={balance.yearStart} className="personal-leave-detail-section" aria-label={"Quỹ phép năm " + leaveYearLabel(balance)}>
          <h3>Quỹ phép năm · {leaveYearLabel(balance)}</h3>
          <dl className="personal-leave-facts">
            <div><dt>Đã tích lũy</dt><dd>{days(balance.earned)}</dd></div>
            <div><dt>Đã dùng</dt><dd>{days(balance.used)}</dd></div>
            <div><dt>Đang giữ chỗ</dt><dd>{days(balance.pending)}</dd></div>
            <div><dt>Khả dụng</dt><dd>{days(balance.available)}</dd></div>
          </dl>
        </section>
      ))}
      <section className="personal-leave-detail-section" aria-label="Lịch sử phê duyệt">
        <h3>Lịch sử phê duyệt</h3>
        {!submitted && decisions.length === 0 && !step && <p>Chưa có lịch sử phê duyệt.</p>}
        {submitted && <p>Đã gửi · {timestamp(submitted.recordedAt,data.timezone)}</p>}
        {decisions.map((decision,index) => (
          <p key={index}>{decision.stepCode && (stepLabels[decision.stepCode] ?? decision.stepCode) + " · "}
            {operations[decision.decision] ?? decision.decision} · {timestamp(decision.decidedAt,data.timezone)}
            {decision.actorId && " · Tài khoản #" + decision.actorId}
            {decision.reason && " · " + decision.reason}</p>
        ))}
        {step && <p>{stepLabels[step.code] ?? step.code} · {statuses[request.status]}
          {step.assigned ? employee ? " · Tài khoản #" + step.assigned : " · Đã phân công người duyệt" : " · Chưa phân công người duyệt"}</p>}
        {step?.blocked && <Alert type="warning">Bước duyệt đang chờ xử lý điều kiện phân công.</Alert>}
      </section>
      <section className="personal-leave-detail-section" aria-label="Lịch sử rút và hủy">
        <h3>Lịch sử rút và hủy</h3>
        {data.withdrawal && <div className="personal-leave-history-item">
          <strong>Đã rút đơn</strong>
          <p>{timestamp(data.withdrawal.withdrawnAt,data.timezone)} · {data.withdrawal.reason}</p>
        </div>}
        {!data.withdrawal && data.cancellations.length === 0 && <p>Chưa có yêu cầu hủy.</p>}
        {data.cancellations.map((cancellation) => (
          <div className="personal-leave-history-item" key={cancellation.id}>
            <strong>{statuses[cancellation.status] ?? cancellation.status}</strong>
            <p>{cancellation.requestCode}{cancellation.submittedAt && " · " + timestamp(cancellation.submittedAt,data.timezone)}</p>
            <p>Lý do yêu cầu hủy · {cancellation.reason}</p>
            {cancellation.status === "PENDING_CANCELLATION_APPROVAL" && <p>Đơn nghỉ gốc vẫn có hiệu lực trong khi chờ duyệt hủy.</p>}
            {cancellation.status === "APPROVED" && <p>Đơn nghỉ gốc đã hủy. Quỹ được hoàn theo điều kiện của đơn gốc.</p>}
            {cancellation.status === "REJECTED" && <p>Lần từ chối này giữ nguyên hiệu lực đơn nghỉ gốc.</p>}
            {data.decisions.filter((decision) => decision.workflowId === cancellation.id).map((decision,index) => (
              <p key={index}>{operations[decision.decision] ?? decision.decision} hủy · {timestamp(decision.decidedAt,data.timezone)}
                {decision.actorId && " · Tài khoản #" + decision.actorId}
                {decision.reason && " · " + decision.reason}</p>
            ))}
          </div>
        ))}
        {data.personalActions?.cancellationBlocked && <Alert type="warning">{data.personalActions.cancellationBlocked}</Alert>}
      </section>
      {data.events.some((event) => event.operation === "EDIT") && (
        <section className="personal-leave-detail-section" aria-label="Lịch sử sửa nháp">
          <h3>Lịch sử sửa nháp</h3>
          {data.events.filter((event) => event.operation === "EDIT").map((event) => (
            <p key={event.version}>Phiên bản {event.version} · {timestamp(event.recordedAt,data.timezone)}</p>
          ))}
        </section>
      )}
    </>
  );
}
