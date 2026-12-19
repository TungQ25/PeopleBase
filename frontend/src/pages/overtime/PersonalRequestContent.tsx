import { Alert } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { date, eventTime, time } from "../my-attendance/format";
import { useData } from "../my-attendance/data";
import { overtimeDuration, states, types, type Line, type Order } from "./model";

const confirmationLabels: Record<string,string> = {
  PENDING_CONFIRMATION:"Chờ xác nhận", OVERDUE_CONFIRMATION:"Quá hạn xác nhận", CONFIRMED:"Đã xác nhận",
  CONFIRMED_NO_OVERTIME:"Đã xác nhận không có tăng ca", CONFIRMATION_EXCEPTION:"Có ngoại lệ xác nhận",
};
const dayLabels: Record<string,string> = { NORMAL_WORKING_DAY:"Ngày làm việc", SCHEDULED_DAY_OFF:"Ngày nghỉ theo lịch", HOLIDAY:"Ngày lễ" };
const benefitLabels: Record<string,string> = {
  NONE:"Không phát sinh quyền lợi", REVIEW_REQUIRED:"Cần đối soát nguồn",
  PAYROLL_SOURCE_PENDING:"Chờ ghi nguồn lương", PAYROLL_SOURCE_RECORDED:"Đã ghi nguồn lương", PAYROLL_SOURCE_REVERSED:"Đã đảo nguồn lương",
  COMPENSATORY_PENDING:"Chờ ghi hoặc đối soát sổ nghỉ bù", COMPENSATORY_RECORDED:"Đã ghi vào sổ nghỉ bù",
};
const eventLabels: Record<string,string> = {
  CREATE:"Tạo đơn", EDIT:"Sửa nháp", SUBMIT:"Gửi duyệt", WITHDRAW:"Rút về nháp", CANCEL:"Hủy đơn",
  APPROVE:"Duyệt đơn", REJECT:"Từ chối đơn", APPROVAL_BLOCKED:"Duyệt bị chặn", CONFIRM:"Xác nhận thực tế",
  CONFIRM_NO_OVERTIME:"Xác nhận không có tăng ca", UNCONFIRM:"Mở lại xác nhận", CORRECT_TYPE:"Hiệu chỉnh hình thức hưởng",
  POST_PAID:"Ghi nguồn lương", REVERSE_PAID:"Đảo nguồn lương", ACKNOWLEDGE_LIMIT:"Ghi nhận ngoại lệ hạn mức",
};
type History = { events: { operation: string; at: string; reason: string | null; detailId: number | null }[] };

export function OvertimeStatus({ value,label }: { value: string; label?: string }) {
  return <span className="personal-ot-status" data-status={value}>{label ?? value}</span>;
}

function DetailLine({ line }: { line: Line }) {
  const calculated = line.calculatedStart && line.calculatedEnd ? `${eventTime(line.calculatedStart,line.timezone)} – ${eventTime(line.calculatedEnd,line.timezone)}` : null;
  const confirmed = line.confirmedStart && line.confirmedEnd ? `${eventTime(line.confirmedStart,line.timezone)} – ${eventTime(line.confirmedEnd,line.timezone)}` : null;
  return (
    <article className="personal-ot-interval">
      <header>
        <h4>{date(line.workDate)} · {dayLabels[line.dayContext] ?? line.dayContext}</h4>
        {line.confirmationStatus && <OvertimeStatus value={line.confirmationStatus} label={confirmationLabels[line.confirmationStatus]} />}
      </header>
      <dl className="personal-ot-facts personal-ot-detail-grid">
        <div><dt>Đề nghị</dt><dd>{time(line.requestedStart)} – {time(line.requestedEnd)}</dd></div>
        <div><dt>Giờ tính từ chấm công</dt><dd>{overtimeDuration(line.calculatedSeconds)}{calculated && <> · {calculated}</>}</dd></div>
        <div><dt>Khung đã duyệt</dt><dd>{line.approvedStart && line.approvedEnd ? `${time(line.approvedStart)} – ${time(line.approvedEnd)}` : "—"}</dd></div>
        <div><dt>Thực tế đã xác nhận</dt><dd>{overtimeDuration(line.confirmedSeconds)}{confirmed && <> · {confirmed}</>}</dd></div>
        <div><dt>Căn cứ chấm công</dt><dd>{line.evidenceMatched ? "Có cặp chấm công đối chiếu" : line.calculationId ? "Chưa đủ cặp chấm công" : "Chưa có kết quả tính"}</dd></div>
        {line.deadline && <div><dt>Hạn xác nhận</dt><dd>{timestamp(line.deadline,line.timezone)}</dd></div>}
      </dl>
      {line.lastVersion > 0 && <p>{line.confirmationId ? `Phiên xác nhận hiện hành ${line.currentVersion}` : `Đã mở lại · Phiên gần nhất ${line.lastVersion}`}</p>}
      {line.stale && <Alert type="warning">Căn cứ chấm công đã thay đổi, cần đối soát kết quả.</Alert>}
      {line.calculationException && <p>Ngoại lệ tính giờ · {line.calculationException}</p>}
      {line.resignationConflict && <Alert type="warning">Khoảng tăng ca vướng ngày làm việc cuối.</Alert>}
    </article>
  );
}

export function PersonalRequestContent({ order, url, employeeName }: { order: Order; url: string; employeeName?: string | null }) {
  const { data, state } = useData<History>(url + "/" + order.id + "/history");
  const timezone = order.details[0]?.timezone;
  const sum = (field: "requestedSeconds" | "approvedSeconds" | "confirmedSeconds") => {
    const values = order.details.map((line) => line[field]).filter((value) => value != null);
    return values.length ? values.reduce((total,value) => total+value,0) : null;
  };
  const confirmed = order.details.filter((line) => line.confirmationId);
  return (<>
    <section className="personal-ot-interval" aria-label="Thông tin đơn">
      <header><h3>{order.requestCode}</h3><OvertimeStatus value={order.status} label={states[order.status]} /></header>
      <dl className="personal-ot-facts personal-ot-detail-grid">
        <div><dt>Nhân viên</dt><dd>{employeeName ?? `#${order.employeeId}`}</dd></div>
        <div><dt>Đề nghị / đã duyệt</dt><dd>{overtimeDuration(sum("requestedSeconds"))} / {overtimeDuration(sum("approvedSeconds"))}</dd></div>
        <div><dt>Hình thức đề nghị</dt><dd>{types[order.originalType] ?? order.originalType}</dd></div>
        <div><dt>Thực tế đã xác nhận</dt><dd>{overtimeDuration(sum("confirmedSeconds"))}</dd></div>
        <div><dt>Lý do</dt><dd>{order.reason}</dd></div>
        <div><dt>Phiên chính sách của đơn</dt><dd>{order.policyVersion}</dd></div>
      </dl>
    </section>
    <section className="personal-ot-section" aria-label="Các khoảng tăng ca">
      <h3>Các khoảng tăng ca</h3>
      {order.details.map((line) => <DetailLine key={line.id} line={line} />)}
    </section>
    <section className="personal-ot-interval" aria-label="Lịch sử xử lý">
      <h3>Lịch sử xử lý</h3>
      {state}
      {data && (data.events.length ? <ol className="personal-ot-history">
        {data.events.map((event,index) => <li key={index}>
          <span>{timestamp(event.at,order.details.find((line) => line.id === event.detailId)?.timezone ?? timezone)}</span>
          <strong>{eventLabels[event.operation] ?? event.operation}</strong>
          {event.reason && <span>{event.reason}</span>}
        </li>)}
      </ol> : <p>Chưa có sự kiện xử lý.</p>)}
    </section>
    <section className="personal-ot-interval" aria-label="Kết quả hưởng">
      <h3>Kết quả hưởng</h3>
      {confirmed.length ? <dl className="personal-ot-facts">
        {confirmed.map((line) => <div key={line.id}>
          <dt>{date(line.workDate)} · {time(line.requestedStart)}</dt>
          <dd>{line.effectiveType && <>{types[line.effectiveType] ?? line.effectiveType} · </>}
            {benefitLabels[line.compensationState ?? ""] ?? "Chưa có trạng thái ghi nhận"}</dd>
        </div>)}
      </dl> : <p>Chưa có khoảng tăng ca được xác nhận.</p>}
      {confirmed.some((line) => line.effectiveType === "PAID") && <p>Trạng thái nguồn lương và trạng thái thanh toán được theo dõi riêng.</p>}
    </section>
    {order.issues.filter((issue) => !issue.resolvedAt).map((issue) => <Alert key={issue.source+issue.id} type="warning">{issue.reason}</Alert>)}
  </>);
}
