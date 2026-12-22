import type { ReactNode } from "react";
import { money } from "./model";
import { displayValue } from "../../utils/localDateTime";
import { names } from "../payroll-policies/model";
export type Version = {
  payslipId: number;
  periodId: number;
  periodCode: string;
  employeeId: number;
  runId: number;
  runVersion: number;
  snapshotVersion: number;
  runStatus: string;
  selected: boolean;
  complete: boolean;
  periodStart: string;
  periodEnd: string;
  originalDueDate: string | null;
  gross: number;
  deductions: number;
  net: number;
};
export type Detail = {
  version: Version;
  currency: string;
  standardMinutes: number | null;
  payableMinutes: number;
  salarySegments: {
    from: string;
    toExclusive: string;
    standardMinutes: number;
    payableMinutes: number;
    amount: number;
  }[];
  workCredits: {
    date: string;
    slot: string;
    standardMinutes: number;
    payableMinutes: number;
    reason: string;
  }[];
  items: {
    id: number;
    component: string;
    direction: string;
    amount: number;
    sourceReferenceId: number;
    quantity: number | null;
    rate: number | null;
    multiplier: number | null;
    formula: string;
  }[];
  confirmedDeductions: {
    bhxh: number;
    bhyt: number;
    bhtn: number;
    pit: number;
  };
  settlement: { outstanding: number; status: string } | null;
};
const date = (s: string | null) => (s ? displayValue(s, "date") : "—");
export function Slip({
  data: d,
  source,
}: {
  data: Detail;
  source?: (ref: number) => ReactNode;
}) {
  const { version: v, confirmedDeductions: c, settlement: s } = d;
  return (
    <div className="pr-box">
      <strong>
        Phiếu #{v.payslipId} · {v.periodCode} · {date(v.periodStart)} –{" "}
        {date(v.periodEnd)}
      </strong>
      <p>
        Hạn trả gốc {date(v.originalDueDate)} · {d.currency}
      </p>
      <div className="summary-grid">
        <div>
          Thu nhập<strong>{money(v.gross)}</strong>
        </div>
        <div>
          Khấu trừ<strong>{money(v.deductions)}</strong>
        </div>
        <div>
          Thực nhận<strong>{money(v.net)}</strong>
        </div>
      </div>
      {s && (
        <p>
          Còn phải trả {money(s.outstanding)} · {s.status}
        </p>
      )}
      <h3>Chi tiết thu nhập và khấu trừ</h3>
      {d.items.map((x) => (
        <details key={x.id}>
          <summary>
            {names[x.component] ?? x.component} · {money(x.amount)}
          </summary>
          <p>
            {x.direction} · {x.formula}
          </p>
          <p>
            Số lượng {x.quantity ?? "—"} · Đơn giá {x.rate ?? "—"} · Hệ số{" "}
            {x.multiplier ?? "—"}
          </p>
          {source?.(x.sourceReferenceId)}
        </details>
      ))}
      <p>
        BHXH {money(c.bhxh)} · BHYT {money(c.bhyt)} · BHTN {money(c.bhtn)} ·
        Thuế TNCN {money(c.pit)}
      </p>
      <details>
        <summary>
          Công hưởng lương · {d.payableMinutes} phút · Chuẩn{" "}
          {d.standardMinutes ?? "—"} phút
        </summary>
        {d.salarySegments.map((x, i) => (
          <p key={i}>
            {date(x.from)} đến trước {date(x.toExclusive)} · {x.payableMinutes}/
            {x.standardMinutes} phút · {money(x.amount)}
          </p>
        ))}
        {d.workCredits.map((x, i) => (
          <p key={i}>
            {date(x.date)} · {x.slot} · {x.payableMinutes}/{x.standardMinutes}{" "}
            phút · {x.reason}
          </p>
        ))}
      </details>
    </div>
  );
}
