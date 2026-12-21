import { TableScroll } from "../../components/Common";
import { displayValue, timestamp } from "../../utils/localDateTime";
import { names } from "../payroll-policies/model";
import { money } from "./model";
import { selfSettlementLabel, type PublishedDocument } from "./selfSlip";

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
    sourceKind: string;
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

export type PersonalDetail = {
  payslip: Detail;
  document: PublishedDocument;
  salarySegments: (Pick<Detail["salarySegments"][number], "from" | "toExclusive" | "payableMinutes" | "amount">
    & { monthlySalary: number | null })[];
  totalPaid: number | null;
};

const date = (value: string | null) => value ? displayValue(value, "date") : "—";
const amount = (value: number | null) => value == null ? "—" : money(value);
const minutes = (value: number | null) => value == null ? "—" : value.toLocaleString("vi-VN");

export function Slip({ data }: { data: PersonalDetail }) {
  const { payslip: d, document, salarySegments, totalPaid } = data;
  const { version: v, confirmedDeductions: c, settlement } = d;
  const payable = d.workCredits.filter((entry) => entry.payableMinutes > 0);
  const payableRange = payable.length ? date(payable[0].date) + " – " + date(payable.at(-1)!.date) : "—";
  const paymentStatus = settlement?.status === "OUTSTANDING" && (totalPaid ?? 0) > 0 && settlement.outstanding > 0
    ? "Đã trả một phần" : selfSettlementLabel(settlement?.status ?? null);
  const earnings = d.items.filter((line) => line.direction === "EARNING");
  const deductions = d.items.filter((line) => line.direction === "DEDUCTION");
  return (
    <div className="pr-self-detail">
      <div>
        <div className="pr-self-title">
          <p className="pr-self-document">Phiếu #{v.payslipId} | Nhân viên #{v.employeeId} | {v.periodCode} | {d.currency}</p>
          <span>Đã phát hành</span>
        </div>
        <dl className="pr-self-detail-facts">
          <div><dt>Kỳ lương</dt><dd>{date(v.periodStart)} – {date(v.periodEnd)}</dd></div>
          <div><dt>Ngày phát hành</dt><dd>{timestamp(document.publishedAt)} · Bản v{document.revision}</dd></div>
          <div><dt>Ngày đầu và cuối có công hưởng lương</dt><dd>{payableRange}</dd></div>
          <div><dt>Tình trạng thanh toán</dt><dd>{paymentStatus}</dd></div>
          {v.originalDueDate && <div><dt>Hạn trả gốc</dt><dd>{date(v.originalDueDate)}</dd></div>}
        </dl>
      </div>
      <section className="pr-self-detail-box" aria-label="Công hưởng lương và căn cứ tính">
        <h3>Công hưởng lương và căn cứ tính</h3>
        <dl className="pr-self-detail-facts">
          <div><dt>Phút công chuẩn toàn kỳ</dt><dd>{minutes(d.standardMinutes)}</dd></div>
          <div><dt>Phút công hưởng lương</dt><dd>{minutes(d.payableMinutes)}</dd></div>
        </dl>
        <h4>Giai đoạn lương</h4>
        <div className="pr-self-segment-table"><TableScroll label="Giai đoạn lương của phiếu cá nhân">
          <table>
            <thead><tr><th scope="col">Hiệu lực</th><th scope="col">Lương tháng</th>
              <th scope="col">Phút hưởng</th><th scope="col">Lương cơ bản</th></tr></thead>
            <tbody>{salarySegments.map((segment) => (
              <tr key={segment.from}>
                <th scope="row">{date(segment.from)} đến trước {date(segment.toExclusive)}</th>
                <td>{amount(segment.monthlySalary)}</td><td>{minutes(segment.payableMinutes)}</td><td>{amount(segment.amount)}</td>
              </tr>
            ))}</tbody>
          </table>
        </TableScroll></div>
      </section>

      <div className="pr-self-detail-columns">
        <section className="pr-self-detail-box" aria-label="Thu nhập">
          <h3>Thu nhập</h3>
          <dl className="pr-self-detail-lines">
            {earnings.map((line) => <div key={line.id}><dt>{names[line.component] ?? line.component}</dt><dd>{amount(line.amount)}</dd></div>)}
            <div className="pr-self-detail-total"><dt>Tổng thu nhập</dt><dd>{amount(v.gross)}</dd></div>
          </dl>
        </section>
        <section className="pr-self-detail-box" aria-label="Khấu trừ">
          <h3>Khấu trừ</h3>
          <dl className="pr-self-detail-lines">
            {deductions.map((line) => line.component === "EMPLOYEE_INSURANCE" ? (
              <div key={line.id}>
                <dt>{names[line.component] ?? line.component}</dt><dd>{amount(line.amount)}</dd>
                <dt>Bảo hiểm xã hội</dt><dd>{amount(c.bhxh)}</dd>
                <dt>Bảo hiểm y tế</dt><dd>{amount(c.bhyt)}</dd>
                <dt>Bảo hiểm thất nghiệp</dt><dd>{amount(c.bhtn)}</dd>
              </div>
            ) : <div key={line.id}><dt>{names[line.component] ?? line.component}</dt><dd>{amount(line.amount)}</dd></div>)}
            <div className="pr-self-detail-total"><dt>Tổng khấu trừ</dt><dd>{amount(v.deductions)}</dd></div>
            <div><dt>Thực nhận</dt><dd>{amount(v.net)}</dd></div>
          </dl>
        </section>
      </div>

      <section className="pr-self-detail-box" aria-label="Tổng hợp thanh toán">
        <div className="pr-self-title"><h3>Tổng hợp thanh toán</h3><span>{paymentStatus}</span></div>
        <dl className="pr-self-payment">
          <div><dt>Thực nhận</dt><dd>{amount(v.net)}</dd></div>
          {totalPaid != null && <div><dt>Đã trả theo đối soát</dt><dd>{amount(totalPaid)}</dd></div>}
          {settlement?.outstanding != null && <div><dt>Còn phải trả</dt><dd>{amount(settlement.outstanding)}</dd></div>}
        </dl>
      </section>
    </div>
  );
}
