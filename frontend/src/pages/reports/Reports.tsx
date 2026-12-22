import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert, PageHeader } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { PayrollReport } from "./PayrollReport";
import { canReadPayrollReport, nonSelfScopes } from "../../routes/permissions";
import { date } from "../my-attendance/format";
import { Work } from "./Work";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "../payroll/payroll.css";
const titles = {
  payroll: "Bảng lương",
  attendance: "Chấm công",
  leave: "Nghỉ phép",
  overtime: "Tăng ca",
};
export type Kind = keyof typeof titles;
export default function Reports() {
  const { account, can } = useAuth();
  const allowed = (Object.keys(titles) as Kind[]).filter((k) =>
    k === "payroll"
      ? canReadPayrollReport(account?.grants)
      : can(k + ".view", nonSelfScopes),
  );
  const [chosen, set] = useState<Kind>();
  const kind = chosen && allowed.includes(chosen) ? chosen : allowed[0];
  return (
    <div className="page am pr">
      <PageHeader
        title="Báo cáo"
        description="Tra cứu theo phạm vi được cấp quyền. Số liệu được lấy trực tiếp từ từng phân hệ."
      />
      <div className="ws-tools">
        {allowed.map((k) => (
          <button
            key={k}
            aria-pressed={kind === k}
            className={
              "button " + (kind === k ? "button-primary" : "button-secondary")
            }
            onClick={() => set(k)}
          >
            {titles[k]}
          </button>
        ))}
      </div>
      {kind && (
        <section
          className="panel ws-panel"
          key={JSON.stringify([kind, account?.grants])}
        >
          <h2>{titles[kind]}</h2>
          {kind === "payroll" ? <PayrollReport /> : <Filter kind={kind} />}
        </section>
      )}
    </div>
  );
}
function Filter({ kind }: { kind: Kind }) {
  const [query, set] = useState<{
      employee: number;
      from: string;
      to: string;
      revision: number;
    }>(),
    [error, fail] = useState("");
  return (
    <>
      <form
        className="ws-tools"
        onSubmit={(e) => {
          e.preventDefault();
          const f = new FormData(e.currentTarget),
            from = String(f.get("from")),
            to = String(f.get("to")),
            employee = Number(f.get("employee"));
          fail("");
          if (
            !from ||
            !to ||
            from > to ||
            Date.parse(to) - Date.parse(from) > 30 * 86400000
          ) {
            set(undefined);
            return fail(
              "Chọn từ 1 đến 31 ngày, ngày cuối không trước ngày đầu.",
            );
          }
          set({ employee, from, to, revision: (query?.revision ?? 0) + 1 });
        }}
      >
        <label>
          ID nhân viên
          <input
            name="employee"
            required
            type="number"
            min="1"
            max={Number.MAX_SAFE_INTEGER}
          />
        </label>
        <label>
          Từ ngày
          <DateTimeField required name="from" />
        </label>
        <label>
          Đến hết ngày
          <DateTimeField required name="to" />
        </label>
        <button className="button button-primary">Xem báo cáo</button>
      </form>
      {error && <Alert>{error}</Alert>}
      {query && (
        <>
          <h3>
            Nhân viên #{query.employee} · {date(query.from)} – {date(query.to)}
          </h3>
          <Work kind={kind} {...query} />
        </>
      )}
    </>
  );
}
