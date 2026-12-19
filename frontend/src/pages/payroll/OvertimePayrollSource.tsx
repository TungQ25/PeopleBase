import { useState } from "react";
import { Alert } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { date } from "../my-attendance/format";
import { useData, post } from "../my-attendance/data";
import { overtimeDuration } from "../overtime/model";
import { outcomesUrl, type Outcome } from "../overtime/outcomeData";

export function OvertimePayrollSource({ detail, employee, period, changed }: {
  detail: number; employee: number; period: number; changed?: () => void;
}) {
  const { can } = useAuth();
  const [revision, refresh] = useState(0);
  const [open, show] = useState(false);
  const [notice, notify] = useState("");
  const result = useData<Outcome>(can("overtime.view",nonSelfScopes) ? outcomesUrl + "/" + detail : null,revision);
  const row = result.data?.row;
  const linked = row?.employee.id === employee ? result.data?.payroll.find((link) => link.periodId === period) : undefined;
  const action = linked?.sourceAction;
  if (!row || !linked) return result.state;
  const title = action === "REVERSE_PAID" ? "Đảo nguồn OT trước khi vào kỳ" : "Chuẩn bị nguồn OT cho kỳ lương";
  return <section className="pr-box" aria-label="Nguồn OT được liên kết">
    <h3>{row.requestCode} · {date(row.workDate)} · Phiên {row.version ?? "—"}</h3>
    {notice && <Alert type="success" onClose={() => notify("")}>{notice}</Alert>}
    <p>{overtimeDuration(row.confirmedSeconds)} · {linked.referenceId != null
      ? "Nguồn đã vào kỳ #" + linked.periodId + " · Tham chiếu #" + linked.referenceId
      : linked.reversalId ? "Đã đảo nguồn #" + linked.reversalId
      : linked.grantId ? "Đã chuẩn bị nguồn #" + linked.grantId : "Chờ chuẩn bị nguồn"}</p>
    {action && <button type="button" className="button button-secondary" onClick={() => show(true)}>{title}</button>}
    {open && action && row.confirmationId != null && <Command title={title} close={() => show(false)}
      submitLabel={title} done={(text) => { notify(text); refresh((value) => value+1); changed?.(); }}
      submit={async (_,requestKey,reason) => {
        await post(`/api/overtime/employees/${employee}/requests/${row.requestId}/compensation`,{
          requestKey,reason,operation:action,confirmationIds:[row.confirmationId],
        });
        return action === "REVERSE_PAID" ? "Đã đảo nguồn OT. Lịch sử nguồn gốc vẫn được giữ."
          : "Đã chuẩn bị nguồn OT. Kỳ lương tiếp tục kiểm tra điều kiện trước khi tính.";
      }}>
      <p>{row.requestCode} · {linked.code} · {overtimeDuration(row.confirmedSeconds)}.</p>
    </Command>}
  </section>;
}
