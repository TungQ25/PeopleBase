import { useState } from "react";
import { Alert } from "../../components/Common";
import { displayValue } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import { snapshotSourceLabel } from "./inputTransitionModel";

const referenceLabels: Record<string, string> = {
  assignmentId: "Phân công", contractId: "Hợp đồng", compensationId: "Phân bổ lương",
  attendanceVersionId: "Phiên công", leaveRequestId: "Yêu cầu nghỉ", overtimeDetailId: "Chi tiết OT",
  bonusProposalId: "Đề xuất thưởng", bonusVersion: "Phiên thưởng", manualInputId: "Khoản nhập tay",
  deductionVersion: "Phiên khấu trừ",
};

export function PayslipSource({ path, reference, expectedKind }: { path: string; reference: number; expectedKind?: string }) {
  const [open, set] = useState(false);
  const { data, state, errorStatus } = useData<Record<string, string | number | null>>(open ? path : null);
  return (
    <>
      <button type="button" className="text-button" onClick={() => set(!open)} aria-expanded={open}>
        {open ? "Ẩn nguồn" : "Xem nguồn"}
      </button>
      {errorStatus === 403 ? <Alert>Bạn chưa có quyền đọc nguồn này.</Alert> : state}
      {data && (data.referenceId !== reference || (expectedKind && data.kind !== expectedKind) ? <Alert>Tham chiếu nguồn không khớp.</Alert> : (
        <>
          <p>Nguồn #{reference} · {snapshotSourceLabel(String(data.kind))}{data.workDate && " · " + displayValue(String(data.workDate), "date")}</p>
          {Object.entries(referenceLabels).map(([key, label]) => data[key] != null && <p key={key}>{label} #{data[key]}</p>)}
        </>
      ))}
    </>
  );
}
