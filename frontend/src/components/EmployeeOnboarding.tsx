import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { ApiRequestError, errorMessage } from "../api/client";
import { employeeApi } from "../api/peoplebase";
import { useAuth } from "../context/AuthContext";
import { vi } from "../locale/vi";
import type { Employee } from "../types";
import { formatDate, formatDateTime } from "../utils/format";
import { Alert, Modal } from "./Common";

type Mode = "join" | "close";

interface Props {
  employee: Employee;
  disabled: boolean;
  onSaved: (updated: Employee, message: string) => void;
  onReload: () => void;
}

export function EmployeeOnboarding({ employee, disabled, onSaved, onReload }: Props) {
  const { can } = useAuth();
  const [mode, setMode] = useState<Mode>();
  if (employee.status !== "PENDING_ONBOARDING") return null;
  const closed = employee.onboardingClosedAt;
  const join = !closed && employee.actions.includes("CONFIRM_JOIN") && can("employee.confirm_join");
  const close = !closed && employee.actions.includes("CANCEL_ONBOARDING") && can("employee.cancel_onboarding");
  return <section className="panel onboarding">
    <h2>{vi.people.onboarding}</h2>
    <dl className="details-list">
      <div><dt>{vi.people.plannedJoinDate}</dt><dd>{formatDate(employee.hireDate)}</dd></div>
      <div><dt>{vi.people.actualJoinDate}</dt><dd>Chưa xác nhận</dd></div>
    </dl>
    {closed ? <Alert type="info">Đã kết thúc tiếp nhận lúc {formatDateTime(closed)}. Hồ sơ được giữ để đối chiếu.</Alert>
      : <p>Chỉ xác nhận khi nhân viên đã thực tế nhận việc. Nếu chỉ dời lịch, hãy giữ hồ sơ ở trạng thái chờ tiếp nhận.</p>}
    {(join || close) && <div className="row-actions">
      {join && <button disabled={disabled} className="button button-primary" onClick={() => setMode("join")}>Xác nhận nhận việc</button>}
      {close && <button disabled={disabled} className="button button-secondary" onClick={() => setMode("close")}>Kết thúc tiếp nhận</button>}
    </div>}
    {mode && (mode === "join" ? join : close) && <OnboardingDialog employee={employee} mode={mode}
      onClose={() => setMode(undefined)} onSaved={onSaved} onReload={onReload} />}
  </section>;
}

function OnboardingDialog({ employee, mode, onClose, onSaved, onReload }:
  Omit<Props, "disabled"> & { mode: Mode; onClose: () => void }) {
  const [date, setDate] = useState("");
  const [error, setError] = useState("");
  const [fields, setFields] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const [stale, setStale] = useState(false);
  const form = useRef<HTMLFormElement>(null);
  const joining = mode === "join";
  const required = !joining || date > employee.hireDate;
  const title = joining ? "Xác nhận nhận việc" : "Kết thúc tiếp nhận";

  useEffect(() => {
    const previous = document.activeElement;
    const dialog = form.current?.closest<HTMLElement>('[role="dialog"]');
    form.current?.querySelector<HTMLElement>("input,textarea")?.focus();
    function keyboard(event: KeyboardEvent) {
      if (event.key === "Escape") dialog?.querySelector<HTMLButtonElement>(".modal-header button")?.click();
      if (event.key !== "Tab" || !dialog) return;
      const enabled = dialog.querySelectorAll<HTMLElement>("button:enabled, input:enabled, textarea:enabled");
      const first = enabled[0], last = enabled[enabled.length - 1];
      if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last?.focus(); }
      if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first?.focus(); }
    }
    document.addEventListener("keydown", keyboard);
    return () => {
      document.removeEventListener("keydown", keyboard);
      if (previous instanceof HTMLElement) previous.focus();
    };
  }, []);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || stale) return;
    const data = new FormData(event.currentTarget);
    const reason = String(data.get("reason") ?? "").trim();
    const evidence = String(data.get("evidenceAssetId") ?? "").trim();
    const errors: Record<string, string> = {};
    if (required && !reason) errors.reason = "Vui lòng nhập lý do.";
    if (evidence && (!/^[1-9]\d*$/.test(evidence) || !Number.isSafeInteger(Number(evidence)))) {
      errors.evidenceAssetId = "Mã tài liệu phải là số nguyên dương hợp lệ.";
    }
    if (joining && date <= employee.dateOfBirth) errors.actualJoinDate = "Ngày nhận việc phải sau ngày sinh.";
    setFields(errors);
    setError("");
    if (Object.keys(errors).length) return;
    const version = employee.version;
    setBusy(true);
    try {
      const updated = joining
        ? await employeeApi.confirmJoin(employee.id, { actualJoinDate: date, version, reason: reason || undefined,
            evidenceAssetId: evidence ? Number(evidence) : undefined })
        : await employeeApi.cancelOnboarding(employee.id, { version, reason, evidenceAssetId: Number(evidence) });
      onSaved(updated, joining ? "Đã xác nhận ngày nhận việc thực tế." : "Đã kết thúc tiếp nhận nhân viên.");
    } catch (cause) {
      if (!(cause instanceof ApiRequestError && Object.values(cause.fieldMessages).includes(errorMessage(cause)))) {
        setError(errorMessage(cause));
      }
      if (cause instanceof ApiRequestError) {
        setFields(cause.fieldMessages);
        setStale(cause.status === 409 || cause.status === 403);
      }
    } finally {
      setBusy(false);
    }
  }

  return <Modal title={title} description={employee.fullName + " · " + employee.employeeCode}
    onClose={() => { if (!busy) { if (stale) onReload(); else onClose(); } }}>
    <form ref={form} className="modal-form" onSubmit={submit} autoComplete="off" onChange={event => {
      if (stale || busy) return;
      const input = event.target;
      if (input instanceof HTMLInputElement || input instanceof HTMLTextAreaElement) {
        const name = input.name;
        setError("");
        setFields(current => name === "actualJoinDate" ? {} : { ...current, [name]: "" });
      }
    }}>
      {error && <Alert>{error}</Alert>}
      <p>{vi.people.plannedJoinDate} · <strong>{formatDate(employee.hireDate)}</strong></p>
      {joining && <label>
        <span>{vi.people.actualJoinDate} *</span>
        <input name="actualJoinDate" type="date" required max={employee.businessDate} disabled={busy || stale}
          value={date} onChange={event => setDate(event.target.value)} />
        {fields.actualJoinDate && <small className="field-error">{fields.actualJoinDate}</small>}
      </label>}
      <Alert type={joining ? "info" : "warning"}>{joining
        ? "Nhân viên sẽ chuyển sang trạng thái đang hoạt động. Nhận việc muộn cần có lý do và minh chứng."
        : "Chỉ dùng khi đã xác minh hủy tiếp nhận hoặc không đến nhận việc. Tài khoản liên kết sẽ bị vô hiệu hóa. Không thể xác nhận nhận việc sau khi kết thúc."}</Alert>
      <label>
        <span>{vi.common.reason}{required && " *"}</span>
        <textarea name="reason" required={required} maxLength={2000} disabled={busy || stale} />
        {fields.reason && <small className="field-error">{fields.reason}</small>}
      </label>
      <label>
        <span>Mã tài liệu minh chứng{required && " *"}</span>
        <input name="evidenceAssetId" inputMode="numeric" pattern="[1-9][0-9]*" required={required} disabled={busy || stale} />
        <small className="field-hint">Dùng mã tài liệu đã có do bạn tải lên.</small>
        {fields.evidenceAssetId && <small className="field-error">{fields.evidenceAssetId}</small>}
      </label>
      <div className="modal-footer">
        {stale ? <button type="button" className="button button-primary" onClick={onReload}>Tải lại hồ sơ</button> : <>
          <button type="button" className="button button-secondary" disabled={busy} onClick={onClose}>{vi.common.cancel}</button>
          <button type="submit" className="button button-primary" disabled={busy}>{busy ? vi.common.saving : title}</button>
        </>}
      </div>
    </form>
  </Modal>;
}
