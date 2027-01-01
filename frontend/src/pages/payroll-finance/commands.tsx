import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { Alert, Modal } from "../../components/Common";
import { ApiRequestError, request } from "../../api/client";
import { useAuth } from "../../context/AuthContext";
import { message, useData } from "../my-attendance/data";
import { label, money, url, type Candidate, type Detail, type Result, type Row } from "./model";

const titles: Record<string, string> = { INSTRUCTION: "Lập chỉ dẫn thanh toán", PAYMENT: "Ghi giao dịch thực tế", RECONCILE: "Đối soát giao dịch", REVERSE: "Ghi đảo giao dịch", EXCEPTION: "Đề xuất ngoại lệ đóng kỳ", EXCEPTION_APPROVE: "Duyệt ngoại lệ", EXCEPTION_REJECT: "Từ chối ngoại lệ", DELIVER: "Cung cấp phiếu bảo mật", DELIVERY_RECEIPT: "Ghi receipt đã xác minh" };
export function Command({ detail, action, row, close, done }: { detail: Detail; action: string; row?: Row; close: () => void; done: () => void }) {
  const { account } = useAuth();
  const [values, change] = useState<Record<string, string>>({ method: "BANK_TRANSFER", status: row?.status === "PENDING" ? "SUCCESS" : "PENDING", paymentDate: detail.businessDate });
  const [pending, busy] = useState(false), [error, fail] = useState(""), [stale, block] = useState(false);
  const [submitted, freeze] = useState(false);
  const controller = useRef<AbortController | null>(null), mounted = useRef(true);
  const attempt = useRef<{ path: string; body: Record<string, unknown> } | null>(null);
  const key = useRef(crypto.randomUUID());
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; controller.current?.abort(); }; }, []);
  const purpose = ({ INSTRUCTION: "BANK_DESTINATION", PAYMENT: "PAYMENT_ATTEMPT", RECONCILE: "PAYMENT_RECONCILIATION", REVERSE: "PAYMENT_REVERSAL", EXCEPTION: "CLOSE_EXCEPTION" } as Record<string, string>)[action];
  const candidates = useData<Candidate[]>(purpose ? `${url}/payslips/${detail.id}/evidence?purpose=${purpose}` : null);
  const recipients = useData<{ documentRevision: number; recipients: { reference: string; maskedLabel: string }[] }>(action === "DELIVER" ? `${url}/payslips/${detail.id}/delivery-recipients` : null);
  const frozen = pending || stale || submitted;
  const field = (name: string, title: string, type = "text", required = true) => <label>{title}<input name={name} type={type} required={required} maxLength={name === "amount" ? undefined : 255} value={values[name] ?? ""} onChange={e => change(v => ({ ...v, [name]: e.target.value }))} pattern={name === "amount" ? "[1-9][0-9]*" : undefined} inputMode={name === "amount" ? "numeric" : undefined} /></label>;
  const select = (name: string, title: string, options: { value: string; label: string }[]) => <label>{title}<select name={name} required value={values[name] ?? ""} onChange={e => change(v => ({ ...v, [name]: e.target.value }))}><option value="">Chọn…</option>{options.map(o => <option key={o.value} value={o.value}>{o.label}</option>)}</select></label>;
  async function submit(event: FormEvent) {
    event.preventDefault();if (pending || stale) return;
    if (!attempt.current) {
      const body: Record<string, unknown> = { version: detail.version, reason: values.reason, idempotencyKey: key.current };
      let path = `${url}/payslips/${detail.id}/`;
      if (action === "INSTRUCTION") { path += "instructions"; Object.assign(body, { method: values.method, destinationAssetId: values.method === "BANK_TRANSFER" ? values.asset : null }); }
      if (action === "PAYMENT") { path += "payments"; Object.assign(body, { instructionId: row?.instruction_id ?? values.instruction, status: values.status, amount: row?.amount ?? values.amount, paymentDate: values.paymentDate, reference: values.reference, evidenceAssetId: values.asset, partialReason: values.partialReason || null, precedingAttemptId: row?.status === "PENDING" ? row.id : null, retryOfFailedId: row?.status === "FAILED" ? row.id : null }); }
      if (action === "REVERSE") { path = `${url}/payments/${row?.id}/reversals`; Object.assign(body, { paymentDate: values.paymentDate, reference: values.reference, evidenceAssetId: values.asset }); }
      if (action === "RECONCILE") { path = `${url}/payments/${row?.id}/reconciliations`; body.evidenceAssetId = values.asset; }
      if (action === "EXCEPTION") { path += "close-exceptions"; Object.assign(body, { supplementaryExpectedDate: values.supplementaryExpectedDate, responsibleAccountId: values.responsibleAccountId, evidenceAssetId: values.asset }); }
      if (action.startsWith("EXCEPTION_")) { path = `${url}/close-exceptions/${row?.id}/decision`; body.action = action.endsWith("APPROVE") ? "APPROVE" : "REJECT"; }
      if (action === "DELIVER") { path += "deliveries"; Object.assign(body, { documentRevision: recipients.data?.documentRevision, recipientReference: values.recipient }); }
      if (action === "DELIVERY_RECEIPT") { path = `${url}/deliveries/${encodeURIComponent(String(row?.deliveryReference))}/receipts`; body.receiptReference = values.receiptReference; }
      attempt.current = { path, body };
      freeze(true);
    }
    busy(true);fail("");controller.current = new AbortController();
    try {
      await request<Result>(attempt.current.path, { method: "POST", body: JSON.stringify(attempt.current.body), signal: controller.current.signal });
      if (mounted.current) done();
    } catch (error) {
      if (mounted.current && !controller.current.signal.aborted) {
        fail(message(error));
        if (error instanceof ApiRequestError && [401, 403, 404, 409].includes(error.status)) block(true);
        // An uncertain response keeps the same command/body/key. Never duplicate a real transaction.
        if (error instanceof ApiRequestError && error.status >= 400 && error.status < 500 && ![401, 403, 404, 409].includes(error.status)) { attempt.current = null;freeze(false); }
      }
    } finally { if (mounted.current) busy(false); }
  }
  return <Modal title={titles[action] ?? action} description={`${String(detail.employee_name)} · ${String(detail.period_code)}`} onClose={() => { if (!pending) close(); }} containerClassName="pf">
    <form className="pf-form" onSubmit={submit}>
      <p>Thực nhận {money(detail.net_amount)} · Còn phải trả {money(detail.outstanding?.outstanding_amount)}. Giữ nguyên hạn gốc {String(detail.original_due_date)}.</p>
      {error && <Alert>{error}{stale && " Đóng biểu mẫu và tải lại dữ liệu trước khi tiếp tục."}</Alert>}
      <fieldset disabled={frozen} className="pf-form">
        {action === "INSTRUCTION" && select("method", "Phương thức", ["BANK_TRANSFER", "CASH"].map(value => ({ value, label: label(value) })))}
        {action === "PAYMENT" && <>{!row && select("instruction", "Chỉ dẫn", detail.instructions.map(r => ({ value: String(r.id), label: `Phiên bản ${r.version_no} · ${label(r.method)}` })))}
          {select("status", "Kết quả thực tế", (row?.status === "PENDING" ? ["SUCCESS", "FAILED"] : ["PENDING", "SUCCESS", "FAILED"]).map(value => ({ value, label: label(value) })))}
          {!row && field("amount", "Số tiền VND (nguyên đồng)")}{field("partialReason", "Lý do thanh toán từng phần", "text", false)}</>}
        {["PAYMENT", "REVERSE"].includes(action) && <>{field("paymentDate", "Ngày giao dịch thực tế", "date")}{field("reference", "Tham chiếu giao dịch đã xác minh")}</>}
        {purpose && !(action === "INSTRUCTION" && values.method === "CASH") && <>{candidates.state}{select("asset", "Chứng từ đã xác minh", (candidates.data ?? []).map(c => ({ value: c.assetId, label: c.label })))}</>}
        {action === "EXCEPTION" && <>{field("supplementaryExpectedDate", "Ngày hẹn bổ sung", "date")}{field("responsibleAccountId", "Mã tài khoản người phụ trách")}</>}
        {action === "DELIVER" && <>{recipients.state}{select("recipient", "Người nhận đã xác minh", (recipients.data?.recipients ?? []).map(r => ({ value: r.reference, label: r.maskedLabel })))}<p>Kênh và thời hạn do chính sách cung cấp bảo mật xác định.</p></>}
        {action === "DELIVERY_RECEIPT" && field("receiptReference", "Tham chiếu receipt từ dịch vụ bảo mật")}
        <label>Lý do<textarea name="reason" required maxLength={2000} value={values.reason ?? ""} onChange={e => change(v => ({ ...v, reason: e.target.value }))} /></label>
        <label><span><input type="checkbox" required /> Tôi đã kiểm tra đúng nhân viên, nguồn và nội dung.</span></label>
      </fieldset>
      <p>Thực hiện bởi {account?.username}. Thao tác không thực hiện chuyển tiền qua ngân hàng.</p>
      <div className="pf-tools"><button type="button" className="button button-secondary" disabled={pending} onClick={close}>Đóng</button><button type="submit" className="button button-primary" disabled={pending || stale || !!purpose && !(action === "INSTRUCTION" && values.method === "CASH") && !candidates.data || action === "DELIVER" && !recipients.data}>{pending ? "Đang ghi nhận…" : submitted ? "Thử lại cùng yêu cầu" : "Xác nhận"}</button></div>
    </form>
  </Modal>;
}
