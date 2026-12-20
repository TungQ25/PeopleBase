import { useState } from "react";
import { Alert } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { names } from "../payroll-policies/model";
import { signed, money } from "./model";
import type { Header, Run, RunReference, Employee, Item } from "./runModel";
export type Detail = {
  period: Header;
  differences: {
    employeeId: number;
    previousRunId: number;
    previousNet: number | null;
    currentNet: number | null;
    grossDelta: number;
    deductionDelta: number;
    netDelta: number;
  }[];
  run: Run;
  previousRun?: RunReference | null;
  blockingIssueCount?: number | null;
  employees: Employee[];
  items: Item[];
  events: {
    id: number;
    action: string;
    actorId: number;
    occurredAt: string;
    reason: string;
  }[];
};
export function Breakdown({
  employees,
  items,
}: {
  employees: Employee[];
  items?: Item[];
}) {
  const [id, select] = useState<number>();
  const employee = employees.find((e) => e.employeeId === id);
  return (
    <>
      <label>
        Chi tiết nhân viên
        <select
          value={id ?? ""}
          onChange={(e) => select(Number(e.target.value) || undefined)}
        >
          <option value="">Chọn nhân viên ({employees.length})</option>
          {employees.map((e) => (
            <option key={e.employeeId} value={e.employeeId}>
              #{e.employeeId} · {money(e.net)}
            </option>
          ))}
        </select>
      </label>
      {employee && (
        <>
          <strong>Nhân viên #{employee.employeeId}</strong>
          <p>
            Thu nhập {money(employee.gross)} · Khấu trừ{" "}
            {money(employee.deductions)} · Thực nhận {money(employee.net)}
          </p>
          {!!employee.reviewIssues?.length && (
            <Alert type="warning">{employee.reviewIssues.join(" · ")}</Alert>
          )}
          {(
            employee.items ??
            items?.filter((x) => x.employeeId === id) ??
            []
          ).map((x, i) => (
            <details key={i}>
              <summary>
                {names[x.component] ?? x.component} ·{" "}
                {x.direction === "DEDUCTION" ? "Khấu trừ" : "Thu nhập"} ·{" "}
                {money(x.amount)}
              </summary>
              <p>{x.formula}</p>
              <p>
                Số lượng {x.quantity ?? "—"} · Đơn giá {x.rate ?? "—"} · Hệ số{" "}
                {x.multiplier ?? "—"}
              </p>
              <p>
                Nguồn {x.sourceKind ?? x.source?.kind} #
                {x.sourceReferenceId ?? x.source?.id}
              </p>
            </details>
          ))}
        </>
      )}
    </>
  );
}
export function RunDetail({ data }: { data: Detail }) {
  const [open, set] = useState(false);
  return (
    <>
      <button type="button" className="text-button" aria-expanded={open} onClick={() => set(!open)}>
        {open ? "Ẩn chi tiết và lịch sử xử lý" : "Xem chi tiết và lịch sử xử lý"}
      </button>
      {open && (
          <>
            {!!data.differences.length && (
              <details>
                <summary>So sánh với lần tính trước</summary>
                {data.differences.map((d) => (
                  <p key={d.employeeId}>
                    NV #{d.employeeId} · Thực nhận từ lần #{d.previousRunId}{" "}
                    {money(d.previousNet)} → {money(d.currentNet)} · Thu nhập{" "}
                    {signed(d.grossDelta)} · Khấu trừ {signed(d.deductionDelta)}{" "}
                    · Thực nhận {signed(d.netDelta)}
                  </p>
                ))}
              </details>
            )}
            <Breakdown employees={data.employees} items={data.items} />
            <details>
              <summary>Lịch sử xử lý</summary>
              {data.events.map((e) => (
                <p key={e.id}>
                  {timestamp(e.occurredAt)} · {e.action} · #{e.actorId} ·{" "}
                  {e.reason}
                </p>
              ))}
            </details>
          </>
      )}
    </>
  );
}
