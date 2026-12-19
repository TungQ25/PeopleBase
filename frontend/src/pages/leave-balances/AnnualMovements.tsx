import { useState } from "react";
import { Alert } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { annualIssueLabels, annualUrl, days, type AnnualDecision, type AnnualSelection } from "./annualData";
import type { Props } from "./Policies";

const actions = { accruals: "Tích lũy tháng", "carry-forward": "Chuyển phép năm trước" };

export function AnnualMovements({ selection, done }: { selection: AnnualSelection; done: Props["done"] }) {
  const [action, choose] = useState<keyof typeof actions>();
  return (
    <details>
      <summary>Tích lũy và chuyển phép</summary>
      <div className="ws-tools">
        {Object.entries(actions).map(([key, label]) => (
          <button type="button" key={key} className="button button-secondary"
            onClick={() => choose(key as keyof typeof actions)}>{label}</button>
        ))}
      </div>
      {action && (
        <Command title={actions[action] + " · Nhân viên #" + selection.id} close={() => choose(undefined)} done={done}
          submit={async (form, requestKey, reason) => {
            const data = action === "accruals" ? {
              month: field(form, "month") + "-01",
              scheduledDays: Number(field(form, "scheduled")),
              qualifyingDays: Number(field(form, "eligible")),
              evidenceAssetId: Number(field(form, "asset")),
            } : undefined;
            if (data && data.qualifyingDays > data.scheduledDays)
              throw new Error("Ngày đủ điều kiện không được vượt số ngày theo lịch.");
            const result = await post<AnnualDecision>(annualUrl(selection) + "/" + action, { requestKey, reason, ...data });
            return (annualIssueLabels[result.outcome] ?? result.outcome) +
              (result.entryNo ? " #" + result.entryNo : "") + " · Khả dụng " + days(result.available) + ".";
          }}>
          <p>Ngày đầu kỳ {date(selection.start)}</p>
          {action === "accruals" ? (
            <>
              <label>Tháng đã kết thúc<DateTimeField kind="month" name="month" required /></label>
              <label>Ngày theo lịch chuẩn<input type="number" name="scheduled" required min="0.5" step="0.5" max="31" /></label>
              <label>Ngày đủ điều kiện<input type="number" name="eligible" required min="0" step="0.5" max="31" /></label>
              <label>ID minh chứng đã lưu<input type="number" name="asset" min="1" max={Number.MAX_SAFE_INTEGER} required /></label>
            </>
          ) : (
            <Alert type="warning">Chuyển số dư hợp lệ từ kỳ liền trước theo hạn mức và chốt kỳ nguồn. Xác minh các khoản giữ chỗ trước khi tiếp tục.</Alert>
          )}
        </Command>
      )}
    </details>
  );
}
