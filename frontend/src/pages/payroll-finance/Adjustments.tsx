import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { Alert, EmptyState, Modal, TableScroll } from "../../components/Common";
import { ApiRequestError, request } from "../../api/client";
import { useAuth } from "../../context/AuthContext";
import { message, useData } from "../my-attendance/data";
import { label, money, roleGrant, url, type Candidate } from "./model";

interface Handover { id: string; payslipId: string; employeeName: string; originPeriod: string; targetPeriod: string; revision: number; remainingNetDelta: string; version: string; received: boolean }
interface Adjustment extends Handover { status: string; signed_amount: string; reason: string; handoverId: string; allowedActions: string[] }
interface Quote { version: string; quoteVersion: string; remainingNetDelta: string; lines: { originItemId: string; component: string; direction: string; signedAmount: string; policyVersion: string }[] }
export default function Adjustments() {
  const { account } = useAuth();
  const [revision, refresh] = useState(0), [notice, show] = useState(""), [form, open] = useState<{ handover: Handover; row?: Adjustment; action: string }>();
  const rows = useData<Adjustment[]>(`${url}/adjustments`, revision), handovers = useData<Handover[]>(`${url}/handovers`, revision);
  const canDraft = roleGrant(account?.grants, "payroll.adjust");
  return <><div className="pf-tools"><h2>Điều chỉnh lương</h2><button className="button button-secondary" onClick={() => refresh(n => n + 1)}>Tải lại</button></div>
    <p>Điều chỉnh ghi riêng vào kỳ đích, giữ nguyên nguồn và phiếu đã duyệt. Chưa mở ghi nhận vào Payroll.</p>{notice && <Alert type="success">{notice}</Alert>}
    <section className="panel"><h3>Gói bàn giao</h3>{handovers.state}{handovers.data?.length === 0 && <EmptyState title="Chưa có gói bàn giao" description="Gói nguồn phải được chuẩn bị và xác minh đúng phiên bản." />}
      {!!handovers.data?.length && <TableScroll label="Gói bàn giao bất biến"><table><thead><tr><th>Nhân viên</th><th>Kỳ gốc → Kỳ đích</th><th>Phiên bản</th><th>Chênh lệch thực nhận</th><th /></tr></thead><tbody>{handovers.data.map(h => <tr key={h.id}><td>{h.employeeName}</td><td>{h.originPeriod} → {h.targetPeriod}</td><td>{h.revision}</td><td>{money(h.remainingNetDelta)}</td><td>{h.received ? "Đã tiếp nhận" : canDraft && <button className="text-button" onClick={() => open({ handover: h, action: "CREATE" })}>Tính và lập nháp</button>}</td></tr>)}</tbody></table></TableScroll>}
    </section><section className="panel"><h3>Danh sách điều chỉnh</h3>{rows.state}{rows.data?.length === 0 && <p>Chưa có điều chỉnh trong phạm vi được cấp.</p>}
      {!!rows.data?.length && <TableScroll label="Điều chỉnh trong phạm vi được cấp"><table><thead><tr><th>Nhân viên</th><th>Kỳ gốc → Kỳ đích</th><th>Chênh lệch component</th><th>Trạng thái</th><th>Lý do</th><th>Thao tác</th></tr></thead><tbody>{rows.data.map(r => <tr key={r.id}><td>{r.employeeName}</td><td>{r.originPeriod} → {r.targetPeriod}</td><td>{money(r.signed_amount)}</td><td>{label(r.status)}</td><td>{r.reason}</td><td><div className="pf-tools">{r.allowedActions.map(a => <button className="text-button" key={a} onClick={() => open({ handover: { ...r, id: r.handoverId }, row: r, action: a })}>{({ EDIT: "Sửa nháp", SUBMIT: "Gửi duyệt", APPROVE: "Duyệt", REJECT: "Từ chối" } as Record<string, string>)[a]}</button>)}</div></td></tr>)}</tbody></table></TableScroll>}
    </section>{form && <AdjustmentForm {...form} close={() => open(undefined)} done={() => { open(undefined); show("Đã ghi nhận điều chỉnh theo đúng phiên bản."); refresh(n => n + 1); }} />}</>;
}
function AdjustmentForm({ handover: h, row, action, close, done }: { handover: Handover; row?: Adjustment; action: string; close: () => void; done: () => void }) {
  const drafting = ["CREATE", "EDIT"].includes(action);
  // Reject intentionally does not request a quote/fresh source or evidence merely to decline a stale draft.
  const quote = useData<Quote>(drafting ? `${url}/handovers/${h.id}/quote` : null);
  const evidence = useData<Candidate[]>(drafting ? `${url}/payslips/${h.payslipId}/evidence?purpose=ADJUSTMENT` : null);
  const [asset, choose] = useState(""), [reason, explain] = useState(row?.reason ?? ""), [error, fail] = useState(""), [pending, busy] = useState(false), [stale, block] = useState(false);
  const [submitted, freeze] = useState(false);
  const attempt = useRef<{ path: string; body: Record<string, unknown>; method: string } | null>(null), key = useRef(crypto.randomUUID()), controller = useRef<AbortController | null>(null), mounted = useRef(true);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; controller.current?.abort(); }; }, []);
  async function submit(event: FormEvent) {
    event.preventDefault();if (pending || stale || drafting && !quote.data) return;
    if (!attempt.current) {
      const body: Record<string, unknown> = { version: drafting ? quote.data?.version : row?.version, reason, idempotencyKey: key.current };
      if (drafting) Object.assign(body, { handoverId: h.id, quoteVersion: quote.data?.quoteVersion, evidenceAssetId: asset });
      else body.action = action;
      attempt.current = { path: `${url}/adjustments${action === "CREATE" ? "" : `/${row?.id}${action === "EDIT" ? "" : "/decision"}`}`, body, method: action === "EDIT" ? "PUT" : "POST" };
      freeze(true);
    }
    fail("");busy(true);controller.current = new AbortController();
    try { await request(attempt.current.path, { method: attempt.current.method, body: JSON.stringify(attempt.current.body), signal: controller.current.signal });if (mounted.current) done(); }
    catch (error) { if (mounted.current && !controller.current.signal.aborted) { fail(message(error));if (error instanceof ApiRequestError && [401, 403, 404, 409].includes(error.status)) block(true);if (error instanceof ApiRequestError && error.status === 400) { attempt.current = null; freeze(false); } } }
    finally { if (mounted.current) busy(false); }
  }
  return <Modal title={drafting ? "Tính và lập điều chỉnh" : action === "SUBMIT" ? "Gửi điều chỉnh để duyệt" : action === "APPROVE" ? "Duyệt điều chỉnh" : "Từ chối điều chỉnh"} description={`${h.employeeName} · ${h.originPeriod} → ${h.targetPeriod}`} containerClassName="pf" onClose={() => { if (!pending) close(); }}>
    <form className="pf-form" onSubmit={submit}>{error && <Alert>{error}{stale && " Đóng và tải lại trước khi tiếp tục."}</Alert>}
      {drafting && <>{quote.state}{evidence.state}{quote.data && <section><h3>Chênh lệch đã xác minh</h3><p>Thực nhận: {money(quote.data.remainingNetDelta)}</p>{quote.data.lines.map(l => <p key={l.originItemId}>{label(l.component)} · {money(l.signedAmount)} · Phiên bản chính sách {l.policyVersion}</p>)}</section>}</>}
      <fieldset className="pf-form" disabled={pending || stale || submitted}>
        {drafting && <label>Chứng từ đã xác minh<select required value={asset} onChange={e => choose(e.target.value)}><option value="">Chọn chứng từ…</option>{evidence.data?.map(c => <option key={c.assetId} value={c.assetId}>{c.label}</option>)}</select></label>}
        <label>Lý do<textarea required maxLength={2000} value={reason} onChange={e => explain(e.target.value)} /></label>
        <label><span><input type="checkbox" required /> Xác nhận đúng nguồn, kỳ đích và nội dung quyết định.</span></label>
      </fieldset>{action === "REJECT" && <p>Từ chối giữ nguyên số tiền, nguồn và nghĩa vụ; không yêu cầu nguồn mới chỉ để từ chối.</p>}
      <div className="pf-tools"><button type="button" disabled={pending} className="button button-secondary" onClick={close}>Đóng</button><button type="submit" className="button button-primary" disabled={pending || stale || drafting && (!quote.data || !evidence.data)}>{pending ? "Đang ghi nhận…" : submitted ? "Thử lại cùng yêu cầu" : "Xác nhận"}</button></div>
    </form>
  </Modal>;
}
