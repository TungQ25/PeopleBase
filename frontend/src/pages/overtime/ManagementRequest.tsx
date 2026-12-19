import { useState } from "react";
import { Alert, Modal, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post, useData } from "../my-attendance/data";
import { date, time } from "../my-attendance/format";
import { timestamp } from "../../utils/localDateTime";
import { Actions } from "./Actions";
import { History } from "./History";
import { Send } from "./Form";
import { OvertimeRequestEditor } from "./OvertimeRequestEditor";
import { OvertimeStatus } from "./PersonalRequestContent";
import { confirmationLabels, dayLabels, overtimeDuration, states, types, type Context, type Line, type Order } from "./model";

const columns = ["Ngày làm thêm", "Đề nghị", "Khung đã duyệt", "Căn cứ chấm công", "Đã tính", "Đã xác nhận", "Phiên xác nhận"];
function interval(start: string | null, end: string | null) {
  return start && end ? `${time(start)} – ${time(end)}` : "—";
}
function duration(order: Order, key: "requestedSeconds" | "approvedSeconds" | "confirmedSeconds") {
  const values = order.details.map((line) => line[key]).filter((value) => value != null);
  return values.length ? overtimeDuration(values.reduce((sum,value) => sum+value,0)) : "—";
}
function evidence(line: Line) {
  return line.evidenceMatched ? "Có cặp chấm công" : line.calculationId ? "Chưa đủ cặp chấm công" : "—";
}

export function ManagementDetail({ id, ctx, employee, canEdit, review, actual, outcome }: {
  id: number; ctx: Context; employee: string; canEdit: boolean; review: () => void; actual: (detail: number) => void;
  outcome: (detail: number) => void;
}) {
  const { account } = useAuth();
  const { data: order, state } = useData<Order>(ctx.url + "/" + id);
  const [entry, setEntry] = useState<"edit" | "send">();
  const editable = order && order.status === "DRAFT" && canEdit && order.requesterId === account?.accountId;
  const dialogCtx = { ...ctx, close:() => setEntry(undefined) };
  return (
    <section className="management-ot-detail" aria-label="Chi tiết đơn tăng ca">
      <div className="ws-tools">
        <button type="button" className="button button-secondary" onClick={ctx.close}>Về danh sách</button>
        {order?.canReview && <button type="button" className="button button-primary" onClick={review}>Xét duyệt</button>}
        {editable && <>
          <button type="button" className="button button-secondary" onClick={() => setEntry("edit")}>Sửa nháp</button>
          <button type="button" className="button button-primary" onClick={() => setEntry("send")}>Gửi duyệt</button>
        </>}
      </div>
      {state}
      {order && <>
        <dl className="panel personal-ot-facts management-ot-order">
          <div><dt>Mã đơn</dt><dd><strong>{order.requestCode}</strong></dd></div>
          <div><dt>Nhân viên</dt><dd>{employee}</dd></div>
          <div><dt>Trạng thái</dt><dd><OvertimeStatus value={order.status} label={states[order.status]} /></dd></div>
          <div><dt>Hình thức đề nghị</dt><dd>{types[order.originalType]}</dd></div>
          <div><dt>Lý do</dt><dd>{order.reason}</dd></div>
          <div><dt>Phiên chính sách</dt><dd>{order.policyVersion}</dd></div>
        </dl>
        <dl className="personal-ot-metrics management-ot-detail-metrics">
          <div className="panel"><dt>Đề nghị</dt><dd>{duration(order,"requestedSeconds")}</dd></div>
          <div className="panel"><dt>Đã duyệt</dt><dd>{duration(order,"approvedSeconds")}</dd></div>
          <div className="panel"><dt>Đã xác nhận</dt><dd>{duration(order,"confirmedSeconds")}</dd></div>
        </dl>
        <section className="panel ws-panel management-ot-list">
          <h2>Các khoảng tăng ca</h2>
          <TableScroll label="Chi tiết các khoảng tăng ca">
            <table>
              <thead><tr>{columns.map((column) => <th scope="col" key={column}>{column}</th>)}</tr></thead>
              <tbody>{order.details.map((line,index) => <tr key={line.id}>
                <td><strong>{date(line.workDate)}</strong><small>{dayLabels[line.dayContext]}</small></td>
                <td>{interval(line.requestedStart,line.requestedEnd)}</td>
                <td>{interval(line.approvedStart,line.approvedEnd)}</td>
                <td>{evidence(line)}</td>
                <td>{overtimeDuration(line.calculatedSeconds)}
                  {line.calculatedStart && line.calculatedEnd && <small>
                    {timestamp(line.calculatedStart,line.timezone).slice(-5)} – {timestamp(line.calculatedEnd,line.timezone).slice(-5)}
                  </small>}</td><td>{overtimeDuration(line.confirmedSeconds)}</td>
                <td>{line.currentVersion != null ? "Phiên " + line.currentVersion : "—"}
                  {line.confirmationStatus && <small>{confirmationLabels[line.confirmationStatus] ?? line.confirmationStatus}</small>}
                  {line.approvedStart && ["APPROVED","COMPLETED"].includes(order.status) &&
                    <button type="button" className="text-button" aria-label={"Đối soát khoảng " + (index+1)}
                      onClick={() => actual(line.id)}>Đối soát</button>}</td>
              </tr>)}</tbody>
            </table>
          </TableScroll>
        </section>
        {order.details.some((line) => line.confirmationId) && <section className="panel ws-panel">
          <h2>Kết quả hưởng</h2>
          <div className="ws-tools">{order.details.map((line,index) => line.confirmationId &&
            <button type="button" className="text-button" key={line.id} onClick={() => outcome(line.id)}>
              Xem kết quả khoảng {index+1} · {date(line.workDate)}
            </button>)}</div>
        </section>}
        <section className="panel ws-panel">
          <h2>Lịch sử phê duyệt</h2>
          <dl className="personal-ot-facts management-ot-review">
            <div><dt>Gửi duyệt</dt><dd>{order.submittedAt ? timestamp(order.submittedAt,order.details[0]?.timezone) : "Chưa gửi"}</dd></div>
            <div><dt>Quyết định</dt><dd>{order.decidedAt ? timestamp(order.decidedAt,order.details[0]?.timezone) +
              (order.decidedBy != null ? " · Tài khoản #" + order.decidedBy : "") : "Chưa có quyết định"}</dd></div>
          </dl>
          {order.decisionReason && <p>{order.decisionReason}</p>}
        </section>
        <section className="panel ws-panel">
          <h2>Lịch sử kiểm toán</h2>
          <History ctx={ctx} r={order} />
        </section>
        <Actions ctx={ctx} r={order} />
        {editable && entry === "edit" && <OvertimeRequestEditor ctx={dialogCtx} employeeLabel={employee} order={order} />}
        {editable && entry === "send" && <Send ctx={dialogCtx} order={order} />}
      </>}
    </section>
  );
}

export function ReviewRequest({ id, ctx, employee, close, blocked }: {
  id: number; ctx: Context; employee: string; close: () => void; blocked: (text: string) => void;
}) {
  const { data: order, state } = useData<Order>(ctx.url + "/" + id);
  if (!order?.canReview) return (
    <Modal title="Xét duyệt đơn tăng ca" containerClassName="management-ot-dialog" onClose={close}>
      <div className="personal-ot-detail">
        {state}
        {order && <Alert type="warning">Đơn hiện không thuộc hàng đợi phê duyệt của bạn.</Alert>}
        <button type="button" data-cancel className="button button-secondary" onClick={close}>Quay lại</button>
      </div>
    </Modal>
  );
  return (
    <Command title="Xét duyệt đơn tăng ca" containerClassName="management-ot-dialog" close={close}
      submitLabel="Lưu quyết định" cancelLabel="Quay lại" done={(text) => { if (text) ctx.done(text); }}
      submit={async (form,requestKey,reason) => {
        const operation = field(form,"decision");
        if (operation !== "APPROVE" && operation !== "REJECT") throw Error("Chọn quyết định.");
        const result = await post<{ status: string; issueId: number | null }>(ctx.url + "/" + order.id + "/actions",
          { operation, requestKey, reason, expectedVersion:order.version });
        if (result.issueId != null) {
          blocked("Đơn " + order.requestCode + " vẫn chờ duyệt do vướng điều kiện. Ngoại lệ #" + result.issueId + ".");
          return "";
        }
        return (result.status === "APPROVED" ? "Đã duyệt " : "Đã từ chối ") + order.requestCode + ".";
      }}>
      <dl className="personal-ot-facts management-ot-review">
        <div><dt>Mã đơn</dt><dd><strong>{order.requestCode}</strong></dd></div>
        <div><dt>Nhân viên</dt><dd>{employee}</dd></div>
        <div><dt>Trạng thái</dt><dd><OvertimeStatus value={order.status} label={states[order.status]} /></dd></div>
        <div><dt>Thời lượng đề nghị</dt><dd>{duration(order,"requestedSeconds")}</dd></div>
        <div><dt>Hình thức hưởng</dt><dd>{types[order.originalType]}</dd></div>
        <div><dt>Lý do đề nghị</dt><dd>{order.reason}</dd></div>
      </dl>
      <ul className="management-ot-intervals">
        {order.details.map((line) => <li key={line.id}>{date(line.workDate)} · {interval(line.requestedStart,line.requestedEnd)}</li>)}
      </ul>
      <label>Quyết định<select name="decision" required defaultValue="">
        <option value="" disabled>Chọn quyết định</option>
        <option value="APPROVE">Duyệt đơn</option>
        <option value="REJECT">Từ chối đơn</option>
      </select></label>
      <p>Khi duyệt, hệ thống kiểm lại lịch, khung giờ, hạn mức và điều kiện nhân viên. Quyết định áp dụng cho toàn bộ đơn.</p>
    </Command>
  );
}
