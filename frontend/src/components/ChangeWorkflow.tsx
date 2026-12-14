import { useEffect, useState } from "react";
import { ApiRequestError, errorMessage } from "../api/client";
import { personnelApi, type Commands, type Detail, type WorkflowAction } from "../api/personnelChanges";
import { Alert, LoadingState, Modal } from "./Common";
import { formatDate } from "../utils/format";
import { approvalStep } from "../locale/labels";

const labels = { submit: "Gửi duyệt", approve: "Phê duyệt", reject: "Từ chối", cancel: "Hủy đề xuất" };
const routes: Record<string, string> = {
  MINOR: "Một bước · Chuyên viên nhân sự hoặc Trưởng phòng Nhân sự",
  MAJOR: "Hai bước · Trưởng phòng Nhân sự → Tổng giám đốc",
  ESCALATED_MINOR: "Một bước · Tổng giám đốc thay bước nhân sự do Trưởng phòng Nhân sự có liên quan",
  ESCALATED_MAJOR: "Một bước · Tổng giám đốc quyết định một lần do Trưởng phòng Nhân sự có liên quan",
};
type Props = { detail: Detail; reload: () => void };

export function ChangeWorkflow({detail, reload}: Props) {
  const [state, setState] = useState<{ commands?: Commands; error?: unknown }>({});
  const [action, setAction] = useState<WorkflowAction>();
  const { entry: { id }, version } = detail;
  useEffect(() => {
    let active = true;
    personnelApi.commands(id, version).then(commands => {
      if (active) setState({commands});
    }, error => { if (active) setState({error}); });
    return () => { active = false; };
  }, [id, version]);
  const {commands, error} = state;
  if (error || commands && version !== commands.version) return <Alert>
    {error ? errorMessage(error) : "Phiên bản đề xuất đã thay đổi."} <button className="text-button" onClick={reload}>Tải lại</button>
  </Alert>;
  if (!commands) return <LoadingState />;
  const available: WorkflowAction[] = [];
  if (commands.canSubmit) available.push("submit");
  if (commands.canDecide) available.push("approve","reject");
  if (commands.canCancel) available.push("cancel");
  const route = commands.route && routes[commands.route];
  const step = commands.stepCode && "Bước " + commands.step + " · " + approvalStep(commands.stepCode);
  return <div className="pc-workflow">
    {route && <p>Tuyến duyệt · {route}</p>}
    {step && <p>{step}{commands.canDecide && <strong> · Đang chờ bạn quyết định</strong>}</p>}
    {commands.cancellationReason && <p>Lý do hủy · {commands.cancellationReason}</p>}
    {commands.unavailable && <Alert type="warning">{commands.unavailable}</Alert>}
    <div className="row-actions">{available.map(item =>
      <button key={item} data-command={item} className={"button button-" +
        (item === "approve" || item === "submit" ? "primary" : "secondary")}
        onClick={() => setAction(item)}>{labels[item]}</button>)}</div>
    {action && <Confirm action={action} commands={commands} detail={detail} close={() => setAction(undefined)} reload={reload}>
      {route && <p>{route}</p>}{step && <p>{step}</p>}
    </Confirm>}
  </div>;
}

function Confirm({action, commands, detail, close, reload, children}: React.PropsWithChildren<Props & {
  action: WorkflowAction; commands: Commands; close: () => void;
}>) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>();
  const [reason, setReason] = useState("");
  const required = action === "reject" || action === "cancel";
  const stale = error instanceof ApiRequestError && [403,404,409].includes(error.status);
  const {entry} = detail;
  async function send() {
    if (busy || stale || required && !reason.trim()) return;
    setBusy(true);
    try {
      await personnelApi.command(entry.id,action,commands,reason.trim());
      reload();
    } catch (e) { setError(e); setBusy(false); }
  }
  return <Modal title={labels[action]} description={entry.code} onClose={() => { if (!busy) close(); }}>
    <form className="pc-form pc-confirm" onSubmit={e => {e.preventDefault(); void send();}}>
      <fieldset disabled={busy || stale}>
        <div className="pc-source"><strong>{entry.employee.fullName} · {entry.employee.employeeCode}</strong>
          <p>Ngày đề xuất hiệu lực · {formatDate(entry.proposedEffectiveDate)}</p>{children}</div>
        {action === "submit" && <p>Sau khi gửi, bạn sẽ không thể sửa nội dung đề xuất.</p>}
        {action === "approve" && <p>Phê duyệt bước này chưa làm thay đổi phân công thực tế.</p>}
        {required && <p>Thao tác sẽ kết thúc đề xuất và giữ nguyên lịch sử đã ghi nhận.</p>}
        {action !== "submit" && <label>Lý do {required ? "(bắt buộc)" : "(không bắt buộc)"}
          <textarea name="reason" rows={3} required={required} maxLength={2000}
            value={reason} onChange={e => setReason(e.target.value)} /></label>}
      </fieldset>
      {!!error && <Alert>{errorMessage(error)} {stale && <button className="text-button" type="button" onClick={reload}>Tải lại</button>}</Alert>}
      <div className="pc-pagination">
        <button className="button button-secondary" type="button" disabled={busy} onClick={close}>Đóng</button>
        <button className="button button-primary" disabled={busy || stale || required && !reason.trim()} type="submit">
          {busy ? "Đang xử lý…" : "Xác nhận " + labels[action].toLowerCase()}</button>
      </div>
    </form>
  </Modal>;
}
