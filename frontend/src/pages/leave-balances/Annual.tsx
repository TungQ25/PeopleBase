import { Ledger } from "./Ledger";
import { useEffect, useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { request, ApiRequestError } from "../../api/client";
import { Alert, LoadingState } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { message, post } from "../my-attendance/data";
import { date, nextDate } from "../my-attendance/format";
import type { EmployeeProps } from "./Assignments";
type Balance = {
  yearStart: string;
  nextYearStart: string;
  entitled: number;
  carryForward: number;
  adjustment: number;
  pending: number;
  priorYearPendingReserve: number;
  used: number;
  available: number;
  closed: boolean;
  issues: { operation: string; basisDate: string; code: string }[];
};
type Decision = { outcome: string; available: number; entryNo: number | null };
const labels: Record<string, string> = {
  OPENED: "Đã khởi tạo quỹ",
  POSTED: "Đã ghi giao dịch",
  BELOW_THRESHOLD: "Chưa đạt ngưỡng tích lũy",
  ISSUE_POLICY: "Thiếu chính sách hợp lệ",
  ISSUE_EMPLOYMENT: "Cần xác minh quan hệ lao động",
  ISSUE_EVIDENCE: "Chưa đủ minh chứng",
};
const actions = {
  open: "Khởi tạo quỹ",
  accruals: "Tích lũy tháng",
  "carry-forward": "Chuyển phép năm trước",
};
export function Annual(props: EmployeeProps) {
  const [start, set] = useState(""),
    [attempt, refresh] = useState(0);
  return (
    <>
      <form
        className="ws-tools"
        onSubmit={(e) => {
          e.preventDefault();
          set(field(new FormData(e.currentTarget), "start"));
          refresh((n) => n + 1);
        }}
      >
        <label>
          Ngày đầu kỳ phép
          <DateTimeField name="start" required />
        </label>
        <button className="button button-primary">Xem quỹ năm</button>
      </form>
      {start && (
        <Account
          {...props}
          key={start + "-" + props.revision + "-" + attempt}
          start={start}
        />
      )}
    </>
  );
}
function Account({
  id,
  done,
  start,
  revision,
}: EmployeeProps & { start: string }) {
  const url = "/api/leave/employees/" + id + "/annual-balances/" + start;
  const { account } = useAuth();
  const [balance, set] = useState<Balance | null>(),
    [error, fail] = useState(""),
    [action, choose] = useState<keyof typeof actions>();
  const canWrite = account?.employeeId !== id;
  useEffect(() => {
    const c = new AbortController();
    request<Balance>(url, { signal: c.signal })
      .then((b) => {
        if (!c.signal.aborted) set(b);
      })
      .catch((e) => {
        if (c.signal.aborted) return;
        if (
          e instanceof ApiRequestError &&
          e.status === 404 &&
          e.message.includes("Chưa khởi tạo")
        )
          set(null);
        else fail(message(e));
      });
    return () => c.abort();
  }, [url]);
  if (error) return <Alert>{error}</Alert>;
  if (balance === undefined) return <LoadingState label="Đang tải quỹ…" />;
  return (
    <>
      <h3>
        Kỳ phép từ {date(start)}{" "}
        {balance && "đến " + date(nextDate(balance.nextYearStart, -1))}
      </h3>
      {balance ? (
        <>
          <div className="summary-grid">
            {Object.entries({
              "Được hưởng": balance.entitled,
              "Chuyển sang": balance.carryForward,
              "Điều chỉnh": balance.adjustment,
              "Đang giữ chỗ": balance.pending,
              "Giữ từ năm trước": balance.priorYearPendingReserve,
              "Đã dùng": balance.used,
              "Khả dụng": balance.available,
            }).map(([name, value]) => (
              <div key={name}>
                {name}
                <strong>{value} ngày</strong>
              </div>
            ))}
          </div>
          {balance.issues.map((i, n) => (
            <Alert type="warning" key={n}>
              {date(i.basisDate)} · {labels[i.code] ?? i.code} · {i.operation}
            </Alert>
          ))}
          <Ledger
            key={revision}
            id={id}
            revision={revision}
            done={done}
            url={url}
            annual
            closed={balance.closed}
          />
          {balance.closed ? (
            <p>Đã chốt chuyển phép.</p>
          ) : (
            canWrite && (
              <div className="ws-tools">
                <button
                  className="button button-secondary"
                  onClick={() => choose("accruals")}
                >
                  Tích lũy tháng
                </button>
                <button
                  className="button button-secondary"
                  onClick={() => choose("carry-forward")}
                >
                  Chuyển phép năm trước
                </button>
              </div>
            )
          )}
        </>
      ) : (
        <>
          <p>Chưa khởi tạo kỳ phép.</p>
          {canWrite && (
            <button
              className="button button-primary"
              onClick={() => choose("open")}
            >
              Khởi tạo quỹ
            </button>
          )}
        </>
      )}
      {action && (
        <Command
          title={actions[action] + " · Nhân viên #" + id}
          close={() => choose(undefined)}
          done={done}
          submit={async (f, requestKey, reason) => {
            const data =
              action === "accruals"
                ? {
                    month: field(f, "month") + "-01",
                    scheduledDays: Number(field(f, "scheduled")),
                    qualifyingDays: Number(field(f, "eligible")),
                    evidenceAssetId: Number(field(f, "asset")),
                  }
                : undefined;
            if (data && data.qualifyingDays > data.scheduledDays)
              throw new Error(
                "Ngày đủ điều kiện không được vượt số ngày theo lịch.",
              );
            const r = await post<Decision>(url + "/" + action, {
              requestKey,
              reason,
              ...data,
            });
            return (
              (labels[r.outcome] ?? r.outcome) +
              (r.entryNo ? " #" + r.entryNo : "") +
              " · Khả dụng " +
              r.available +
              " ngày."
            );
          }}
        >
          <p>Ngày đầu kỳ {date(start)}</p>
          {action === "open" && (
            <p>
              Khởi tạo quỹ trống. Số phép được ghi nhận riêng theo tháng đủ điều
              kiện.
            </p>
          )}
          {action === "accruals" && (
            <>
              <label>
                Tháng đã kết thúc
                <DateTimeField kind="month" name="month" required />
              </label>
              <label>
                Ngày theo lịch chuẩn
                <input
                  type="number"
                  name="scheduled"
                  required
                  min="0.5"
                  step="0.5"
                  max="31"
                />
              </label>
              <label>
                Ngày đủ điều kiện
                <input
                  type="number"
                  name="eligible"
                  required
                  min="0"
                  step="0.5"
                  max="31"
                />
              </label>
              <label>
                ID minh chứng đã lưu
                <input
                  type="number"
                  min="1"
                  name="asset"
                  required
                  max={Number.MAX_SAFE_INTEGER}
                />
              </label>
            </>
          )}
          {action === "carry-forward" && (
            <Alert type="warning">
              Chuyển số dư hợp lệ từ kỳ liền trước theo hạn mức và chốt kỳ
              nguồn. Xác minh các khoản giữ chỗ trước khi tiếp tục.
            </Alert>
          )}
        </Command>
      )}
    </>
  );
}
