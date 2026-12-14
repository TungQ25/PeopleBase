import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { Alert } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { date } from "../my-attendance/format";
import { post, useData } from "../my-attendance/data";
import { Command } from "./Command";
import type { PeriodProps } from "./Periods";
import { canPublish } from "./periodRules";

type Check = {
  periodId: number;
  version: number;
  state: string;
  ready: boolean;
  employeeCount: number;
  observedAt: string;
  reasons: string[];
  blockedEmployees: {
    employeeId: number;
    days: { workDate: string; issueIds: number[]; reasons: string[] }[];
  }[];
};
const causes: Record<string, string> = {
  NOT_REVIEWING: "Kỳ chưa chuyển sang rà soát",
  MISSING_REVIEW: "Thiếu bằng chứng rà soát",
  DOWNSTREAM_LOCKED: "Dữ liệu liên quan đã khóa",
  PERIOD_NOT_ENDED: "Kỳ chưa kết thúc",
  NO_COVERAGE: "Chưa có lịch thuộc kỳ",
  OVERTIME_BLOCKED: "Còn vướng dữ liệu tăng ca",
  OPEN_ISSUES: "Còn ngoại lệ chặn chốt công",
  UNRESOLVED_MEMBERSHIP: "Chưa xác định đủ nhân viên thuộc kỳ",
  NOT_CALCULATED: "Chưa tính công",
  STALE: "Nguồn công đã thay đổi",
};
const explain = (code: string) => causes[code] ?? "Cần kiểm tra · " + code;
export function Closing({ p, done }: PeriodProps) {
  const { can } = useAuth();
  const [attempt, check] = useState(0),
    [action, set] = useState<"review" | "finalize">();
  const url = "/api/attendance/periods/" + p.id;
  const { data, state } = useData<Check>(
    attempt ? url + "/finalization-readiness" : null,
    attempt,
  );
  const start =
    (p.state === "OPEN" || p.state === "REOPENED") &&
    can("attendance.manage_period", nonSelfScopes);
  const publish =
    data &&
    canPublish(p, data) &&
    can("attendance.finalize_period", nonSelfScopes);
  const title =
    action === "review"
      ? "Bắt đầu rà soát"
      : p.currentFinalizedVersionNo
        ? "Chốt lại kỳ"
        : "Chốt kỳ";
  return (
    <>
      <div className="ws-tools">
        {start && (
          <button
            className="button button-secondary"
            onClick={() => set("review")}
          >
            Bắt đầu rà soát
          </button>
        )}
        <button
          className="button button-secondary"
          onClick={() => check((n) => n + 1)}
        >
          Kiểm tra điều kiện chốt
        </button>
        {publish && (
          <button
            className="button button-primary"
            onClick={() => set("finalize")}
          >
            {p.currentFinalizedVersionNo ? "Chốt lại kỳ" : "Chốt kỳ"}
          </button>
        )}
      </div>
      {state}
      {data &&
        (p.version !== data.version || p.state !== data.state ? (
          <Alert>Kỳ đã thay đổi. Hãy tải lại kỳ trước khi tiếp tục.</Alert>
        ) : (
          <div>
            <Alert type={data.ready ? "success" : "warning"}>
              {data.ready ? "Đủ điều kiện chốt" : "Chưa đủ điều kiện chốt"} ·{" "}
              {data.employeeCount} nhân viên · {timestamp(data.observedAt)}
            </Alert>
            {data.reasons.length > 0 && (
              <ul>
                {data.reasons.map((c) => (
                  <li key={c}>{explain(c)}</li>
                ))}
              </ul>
            )}
            {data.blockedEmployees.map((e) => (
              <details key={e.employeeId}>
                <summary>
                  Nhân viên #{e.employeeId} · {e.days.length} ngày cần kiểm tra
                </summary>
                {e.days.map((d) => (
                  <p key={d.workDate}>
                    {date(d.workDate)} · {d.reasons.map(explain).join(", ")}{" "}
                    {d.issueIds.length > 0 &&
                      " · Ngoại lệ #" + d.issueIds.join(", #")}
                  </p>
                ))}
              </details>
            ))}
            {data.blockedEmployees.length > 0 && (
              <a href="/attendance" target="_blank" rel="noreferrer">
                Mở quản lý chấm công để đối chiếu
              </a>
            )}
          </div>
        ))}
      {action && (action === "review" ? start : publish) && (
        <Command
          title={title + " #" + p.id}
          close={() => set(undefined)}
          done={done}
          submit={async (_, __, reason) => {
            const result = await post<{
              reviewVersionNo: number;
              currentFinalizedVersionNo: number;
              employeeCount: number;
            }>(url + "/" + action, { reason, expectedVersion: p.version });
            return action === "review"
              ? "Kỳ #" +
                  p.id +
                  " đang rà soát phiên " +
                  result.reviewVersionNo +
                  ". Kiểm tra điều kiện chốt trước khi ghi."
              : "Đã chốt kỳ #" +
                  p.id +
                  " · Phiên " +
                  result.currentFinalizedVersionNo +
                  " · " +
                  result.employeeCount +
                  " nhân viên.";
          }}
        >
          <p>
            Chu kỳ #{p.cycleId} · {date(p.startDate)} – {date(p.endDate)}
          </p>
          <p>
            {action === "review"
              ? "Tạo phiên rà soát mới cho toàn kỳ."
              : "Ghi chính thức phiên " +
                ((p.currentFinalizedVersionNo ?? 0) + 1) +
                " cho " +
                data?.employeeCount +
                " nhân viên. Chỉ có thể sửa công sau khi mở lại kỳ hợp lệ."}
          </p>
        </Command>
      )}
    </>
  );
}
