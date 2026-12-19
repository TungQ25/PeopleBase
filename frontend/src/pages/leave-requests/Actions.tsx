import { Command } from "../attendance/Command";
import { Alert, TableScroll } from "../../components/Common";
import { field } from "../attendance/field";
import { post } from "../my-attendance/data";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { days } from "../leave-balances/annualData";
import { date } from "../my-attendance/format";
import { leaveYearLabel, path, stepLabels, types, statuses, units, type Details, type Context } from "./data";

export type Choice = {
  operation: string;
  workflowId: number;
  version: number;
  title: string;
};
export function Buttons({
  ctx,
  data,
  pick,
}: {
  ctx: Context;
  data: Details;
  pick: (choice: Choice) => void;
}) {
  const { account, can } = useAuth();
  const r = data.request;
  const actions: Choice[] = [];
  const other = account?.employeeId !== ctx.employee;
  const grant = (name: string) => can("leave." + name, nonSelfScopes);
  const requester =
    other && data.createdByMe && grant("create_for_others");
  if (requester && (r.status === "DRAFT" || r.status.startsWith("PENDING")))
    actions.push({
      operation: "WITHDRAW",
      title: "Rút đơn",
      workflowId: r.id,
      version: r.version,
    });
  if (
    requester &&
    r.status === "APPROVED" &&
    can("leave.cancel_request") &&
    !data.steps.length
  )
    actions.push({
      operation: "REQUEST_CANCEL",
      title: "Đề nghị hủy",
      workflowId: r.id,
      version: r.version,
    });
  for (const review of data.review) {
    const step = data.steps.find((item) => item.workflowId === review.workflowId);
    if (!step) continue;
    const child = data.cancellations.find((item) => item.id === review.workflowId);
    const version = child?.version ?? r.version;
    const target = { workflowId: review.workflowId, version };
    if (review.approve) actions.push({ ...target, operation: "APPROVE", title: child ? "Duyệt hủy"
      : step.code === "MANAGER" ? "Duyệt bước quản lý" : step.code === "HR" ? "Duyệt cuối HR" : "Duyệt đơn" });
    if (review.reject) actions.push({ ...target, operation: "REJECT", title: child ? "Từ chối hủy" : "Từ chối đơn" });
    if (review.reroute) actions.push({ ...target, operation: "REROUTE", title: "Đổi người duyệt" });
  }
  return (
    <>
    {data.review.map((item) => item.approvalBlocker && <Alert key={item.workflowId} type="warning">{item.approvalBlocker}</Alert>)}
    <div className="ws-tools">
      {actions.map((a) => (
        <button
          key={a.workflowId + "/" + a.operation}
          className={
            "button " +
            (a.operation === "APPROVE" ? "button-primary" : "button-secondary")
          }
          onClick={() => pick(a)}
        >
          {a.title}
        </button>
      ))}
    </div>
    </>
  );
}
export function Action({
  ctx,
  data,
  choice,
  close,
}: {
  ctx: Context;
  data: Details;
  choice: Choice;
  close: () => void;
}) {
  const { operation, workflowId, version: expectedVersion, title } = choice;
  const r = data.request;
  const child = data.cancellations.find((item) => item.id === workflowId);
  const step = data.steps.find((item) => item.workflowId === workflowId);
  const review = data.review.find((item) => item.workflowId === workflowId);
  const reroute = operation === "REROUTE";
  const manager = step?.code === "MANAGER" && operation === "APPROVE";
  const decision = operation === "APPROVE" || operation === "REJECT";
  const balancePreview = !child && decision && !manager ? data.requestBalances.filter((item) => !item.closed && item.requestPending > 0) : [];
  const impact = reroute ? "Giữ nguyên bước duyệt, trạng thái đơn và số dư. Chỉ thay người được phân công."
    : child ? operation === "APPROVE" ? "Đơn gốc chuyển sang Đã hủy. Hệ thống hoàn quỹ đủ điều kiện theo nguồn đã ghi."
      : "Đơn gốc giữ trạng thái Đã duyệt và quỹ giữ nguyên."
    : manager ? "Đơn chuyển sang bước HR. Khoản giữ chỗ và số dư giữ nguyên."
    : operation === "APPROVE" ? "Khi duyệt cuối, quỹ đang giữ chỗ chuyển sang đã dùng theo nguồn đã ghi."
    : operation === "REJECT" ? "Đơn chuyển sang Đã từ chối. Quỹ đang giữ chỗ được giải phóng theo điều kiện của từng kỳ."
    : operation === "REQUEST_CANCEL" ? "Đơn gốc còn hiệu lực trong khi yêu cầu hủy chờ duyệt."
    : "Đơn chuyển sang Đã hủy. Nếu đã giữ chỗ, quỹ được giải phóng theo quy định.";
  return (
    <Command
      title={title}
      close={close}
      done={ctx.done}
      containerClassName="management-leave-dialog leave-review-dialog"
      cancelLabel="Quay lại"
      submitLabel={"Xác nhận " + title.charAt(0).toLocaleLowerCase("vi-VN") + title.slice(1)}
      submitDisabled={reroute && !review?.candidates.length}
      submit={async (f, requestKey, reason) => {
        const alternateAccountId =
          operation === "REROUTE" ? Number(field(f, "alternate")) : undefined;
        const v = await post<{ status: string; workflowId: number }>(
          path(ctx.employee) + "/" + workflowId + "/actions",
          {
            operation,
            expectedVersion,
            requestKey,
            reason,
            alternateAccountId,
          },
        );
        return (
          title +
          " · " +
          (child?.requestCode ?? r.requestCode) +
          " · " +
          (statuses[v.status] ?? v.status)
        );
      }}
    >
      <dl className="personal-leave-facts">
        <div><dt>Đơn nghỉ</dt><dd>{r.requestCode} · {statuses[r.status]}</dd></div>
        <div><dt>Nhân viên</dt><dd>{ctx.employeeLabel ?? "Nhân viên #" + ctx.employee}</dd></div>
        <div><dt>Loại nghỉ</dt><dd>{types[r.leaveType]} · {days(r.requestedDays)}</dd></div>
        <div><dt>Ngày nghỉ</dt><dd>{date(r.firstDate)}{r.firstDate !== r.lastDate && " – " + date(r.lastDate)}</dd></div>
        {step && <div><dt>Bước xử lý</dt><dd>{stepLabels[step.code] ?? step.code}</dd></div>}
        {child && <><div><dt>Yêu cầu hủy</dt><dd>{child.requestCode} · {statuses[child.status]}</dd></div>
          <div><dt>Lý do yêu cầu hủy</dt><dd>{child.reason}</dd></div></>}
      </dl>
      {reroute && (
        <>
          <dl className="personal-leave-facts">
            <div><dt>Người duyệt gốc</dt><dd>{review?.originalApprover ? "Tài khoản #" + review.originalApprover : "Chưa xác định"}</dd></div>
            <div><dt>Đang phân công</dt><dd>{step?.assigned ? "Tài khoản #" + step.assigned : "Chưa phân công"}</dd></div>
          </dl>
          {!review?.candidates.length && <Alert type="warning">Chưa tìm được người thay thế đủ điều kiện.</Alert>}
          <label>
            Người duyệt thay thế
            <select name="alternate" required defaultValue="">
              <option value="">Chọn người đủ điều kiện</option>
              {review?.candidates.map((candidate) => <option key={candidate.id} value={candidate.id}>
                {candidate.label ?? "Tài khoản #" + candidate.id}</option>)}
            </select>
          </label>
        </>
      )}
      <section className="personal-leave-detail-section" aria-label="Tác động của thao tác">
        <h3>Tác động của thao tác</h3>
        <p>{impact}</p>
        {decision && <p>Máy chủ kiểm lại phiên bản, quyền và điều kiện hiện hành trước khi ghi quyết định.</p>}
      </section>
      {balancePreview.map((balance) => <section key={balance.yearStart} className="personal-leave-detail-section"
        aria-label={"Dự kiến quỹ phép " + leaveYearLabel(balance)}>
        <h3>Dự kiến quỹ phép · {leaveYearLabel(balance)}</h3>
        <TableScroll label="So sánh quỹ phép">
          <table className="personal-leave-detail-table">
            <thead><tr><th scope="col">Quỹ phép</th><th scope="col">Hiện tại</th><th scope="col">Dự kiến</th></tr></thead>
            <tbody>
              <tr><th scope="row">Đã dùng</th><td>{days(balance.used)}</td><td>{days(balance.used + (operation === "APPROVE" ? balance.requestPending : 0))}</td></tr>
              <tr><th scope="row">Giữ chỗ</th><td>{days(balance.pending)}</td><td>{days(balance.pending-balance.requestPending)}</td></tr>
              <tr><th scope="row">Khả dụng</th><td>{days(balance.available)}</td><td>{days(balance.available + (operation === "REJECT" ? balance.requestPending : 0))}</td></tr>
            </tbody>
          </table>
        </TableScroll>
      </section>)}
    </Command>
  );
}

export function PersonalAction({ ctx, data, operation, close }: {
  ctx: Context;
  data: Details;
  operation: "WITHDRAW" | "REQUEST_CANCEL";
  close: () => void;
}) {
  const r = data.request;
  const cancellation = operation === "REQUEST_CANCEL";
  const title = cancellation ? "Yêu cầu hủy đơn nghỉ" : "Rút đơn nghỉ";
  const dates = new Map<string,string[]>();
  for (const shift of (cancellation && data.effectiveShifts.length ? data.effectiveShifts : data.shifts)) {
    dates.set(shift.date,[...(dates.get(shift.date) ?? []),shift.unit]);
  }

  return (
    <Command title={title} close={close} done={ctx.done} containerClassName="personal-leave-action"
      cancelLabel="Quay lại" submitLabel={cancellation ? "Gửi yêu cầu hủy" : "Xác nhận rút đơn"}
      submit={async (_form, requestKey, reason) => {
        await post(path(ctx.employee) + "/" + r.id + "/actions",{
          operation, expectedVersion: r.version, requestKey, reason,
        });
        return cancellation ? "Đã gửi yêu cầu hủy đơn " + r.requestCode + "." : "Đã rút đơn " + r.requestCode + ".";
      }}
      afterReason={cancellation ? <div className="personal-leave-action-note">
        <p>Đơn gốc vẫn có hiệu lực trong khi chờ. Duyệt hủy sẽ hủy đơn gốc và hoàn quỹ đủ điều kiện. Từ chối hủy sẽ giữ nguyên đơn gốc.</p>
        <p>Chỉ gửi trước khi bắt đầu ca nghỉ đầu tiên. Sau mốc này, đơn cần được hiệu chỉnh theo thẩm quyền.</p>
      </div> : <p>{r.status === "DRAFT" ? "Đơn nháp sẽ chuyển sang Đã hủy." :
        "Đơn sẽ chuyển sang Đã hủy. Phần quỹ đang giữ chỗ sẽ được giải phóng theo quy định."}</p>}
    >
      <dl className="personal-leave-facts">
        <div><dt>{cancellation ? "Đơn gốc" : "Mã đơn"}</dt><dd>{r.requestCode}</dd></div>
        <div><dt>Loại nghỉ</dt><dd>{types[r.leaveType] ?? r.leaveType}</dd></div>
        <div><dt>{cancellation ? "Trạng thái đơn gốc" : "Trạng thái"}</dt><dd>{statuses[r.status] ?? r.status}</dd></div>
        <div><dt>Ngày / ca nghỉ</dt><dd>{Array.from(dates,([day,slots]) => (
          <div key={day}>{date(day)} · {slots.includes("MORNING_SHIFT") && slots.includes("AFTERNOON_SHIFT") ? units.DAY :
            slots.map((slot) => units[slot] ?? slot).join(", ")}</div>
        ))}</dd></div>
        <div><dt>Số ngày đề nghị</dt><dd>{days(r.requestedDays)}</dd></div>
      </dl>
    </Command>
  );
}
