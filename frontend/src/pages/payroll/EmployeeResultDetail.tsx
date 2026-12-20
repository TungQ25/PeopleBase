import { useEffect, useRef } from "react";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { displayValue } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import { names } from "../payroll-policies/model";
import { labels } from "./model";
import { sourceMoney, sourceName, sourceMinutes } from "./sourceReviewModel";
import { sameRunReview, type Header, type Run, type Employee, type Item } from "./runModel";

type Insurance = { bhxh: number; bhyt: number; bhtn: number };

type EmployeeResult = {
  period: Header;
  run: Run;
  employee: Employee;
  resultId: number;
  periodStart: string;
  periodEnd: string;
  originalDueDate: string | null;
  work: {
    standardMinutes: number | null;
    payableMinutes: number | null;
    firstPayableDate: string | null;
    lastPayableDate: string | null;
  } | null;
  salarySegments: {
    from: string;
    toExclusive: string;
    payableMinutes: number;
    monthlySalary: number | null;
    amount: number;
    sourceReferenceId: number;
  }[];
  confirmedDeductions: Insurance | null;
  items: Item[];
};

const date = (value: string | null) => value ? displayValue(value, "date") : "—";
const amount = (value: number | null | undefined) => value == null ? "—" : sourceMoney(value);
const sourceNames: Record<string, string> = {
  COMPENSATION: "Phân bổ lương hoặc phụ cấp", DEDUCTION: "Đầu vào thuế và bảo hiểm đã khóa",
  PAID_OT: "Xác nhận OT trả tiền", KPI_BONUS: "Thưởng KPI đã duyệt", MANUAL: "Khoản nhập tay đã xác nhận",
};

export function EmployeeResultDetail({ path, header, run, employee, revision, back }: {
  path: string; header: Header; run: Run; employee: number; revision: number; back: () => void;
}) {
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => { heading.current?.focus(); }, []);
  const { data, state } = useData<EmployeeResult>(`${path}/runs/${run.version}/employees/${employee}`, revision);
  const valid = data && sameRunReview(header, run, data) && data.employee.employeeId === employee;
  return (
    <section className="pr-periods" aria-label="Chi tiết kết quả nhân viên">
      <div className="ws-tools">
        <button type="button" className="text-button" onClick={back}>Về danh sách nhân viên</button>
        <h4 tabIndex={-1} ref={heading}>Kết quả tính lương nhân viên #{employee}</h4>
      </div>
      {state}
      {data && !valid && <Alert>Kỳ, phiên hoặc nhân viên đã thay đổi. Tải lại kết quả để đối chiếu.</Alert>}
      {data && valid && <EmployeeCalculation data={data} />}
    </section>
  );
}

function EmployeeCalculation({ data }: { data: EmployeeResult }) {
  const { run, employee, work, salarySegments, items } = data;
  const earnings = items.filter((line) => line.direction === "EARNING");
  const deductions = items.filter((line) => line.direction === "DEDUCTION");
  const others = items.filter((line) => line.direction !== "EARNING" && line.direction !== "DEDUCTION");
  return (
    <>
      <dl className="pr-period-facts pr-source-cards">
        <div><dt>Bản ghi kết quả</dt><dd>#{data.resultId}<small>Nhân viên #{employee.employeeId}</small></dd></div>
        <div><dt>Phiên tính / Bản chụp</dt><dd>#{run.id} · Phiên {run.version}
          <small>Bản chụp #{run.snapshotId} · Phiên {run.snapshotVersion}</small></dd></div>
        <div><dt>Trạng thái phiên tính</dt><dd>{run.status === "SUPERSEDED" ? "Đã thay thế" : labels[run.status] ?? run.status}</dd></div>
        <div><dt>Kỳ lương</dt><dd>{date(data.periodStart)} – {date(data.periodEnd)}</dd></div>
        <div><dt>Trạng thái hiện tại của kỳ</dt><dd>{labels[data.period.status] ?? data.period.status}</dd></div>
        <div><dt>Hạn trả gốc</dt><dd>{date(data.originalDueDate)}</dd></div>
      </dl>
      <dl className="pr-period-facts pr-source-cards">
        <div><dt>Phút chuẩn toàn kỳ</dt><dd>{sourceMinutes(work?.standardMinutes ?? null)}</dd></div>
        <div><dt>Phút hưởng lương đã ghi</dt><dd>{sourceMinutes(work?.payableMinutes ?? null)}</dd></div>
        <div><dt>Ngày đầu và cuối có phút hưởng</dt><dd>{work?.firstPayableDate && work.lastPayableDate
          ? date(work.firstPayableDate) + " – " + date(work.lastPayableDate) : "—"}</dd></div>
      </dl>
      {!run.complete && <Alert type="warning">Phiên cũ thiếu dấu vết tính. Chỉ hiển thị dữ liệu đã lưu.</Alert>}
      <h4>Giai đoạn lương</h4>
      {salarySegments.length ? (
        <div className="pr-period-table"><TableScroll label="Giai đoạn lương đã ghi"><table>
          <thead><tr><th scope="col">Hiệu lực</th><th scope="col">Mức lương tháng</th>
            <th scope="col">Phút hưởng</th><th scope="col">Lương cơ bản</th></tr></thead>
          <tbody>{salarySegments.map((segment) => <tr key={segment.from}>
            <th scope="row">{date(segment.from)} đến trước {date(segment.toExclusive)}
              <small>Tham chiếu #{segment.sourceReferenceId}</small></th>
            <td>{amount(segment.monthlySalary)}</td><td>{sourceMinutes(segment.payableMinutes)}</td>
            <td>{amount(segment.amount)}</td>
          </tr>)}</tbody>
        </table></TableScroll></div>
      ) : <EmptyState title="Chưa có giai đoạn lương đã xác minh"
        description="Giai đoạn lương được lấy theo phiên tính đang xem." />}
      <CalculationLines title="Thu nhập" rows={earnings} total={employee.gross}/>
      <CalculationLines title="Khấu trừ" rows={deductions} total={employee.deductions} insurance={data.confirmedDeductions}/>
      {others.length > 0 && <CalculationLines title="Khoản chưa phân loại" rows={others} />}
      <dl className="pr-period-facts pr-source-cards">
        <div><dt>Tổng thu nhập</dt><dd>{amount(employee.gross)}</dd></div>
        <div><dt>Tổng khấu trừ</dt><dd>{amount(employee.deductions)}</dd></div>
        <div><dt>Thực nhận</dt><dd><strong>{amount(employee.net)}</strong></dd></div>
      </dl>
      {employee.net != null && employee.net < 0 && <Alert type="warning">Thực nhận âm cần xử lý trước khi duyệt.</Alert>}
    </>
  );
}

function CalculationLines({ title, rows, total, insurance }: {
  title: string; rows: Item[]; total?: number | null; insurance?: Insurance | null;
}) {
  return (
    <section className="pr-periods" aria-label={title}>
      <h4>{title}</h4>
      {rows.length ? <div className="pr-period-table"><TableScroll label={`Các khoản ${title.toLowerCase()}`}><table>
        <thead><tr><th scope="col">Khoản</th><th scope="col">Căn cứ đã ghi</th><th scope="col">Số tiền</th></tr></thead>
        <tbody>{rows.map((line, index) => (
          <tr key={line.component + ":" + line.sourceReferenceId + ":" + index}>
            <th scope="row">{names[line.component] ?? line.component}
              {line.component === "EMPLOYEE_INSURANCE" && insurance && <>
                <small>BHXH {amount(insurance.bhxh)}</small>
                <small>BHYT {amount(insurance.bhyt)}</small>
                <small>BHTN {amount(insurance.bhtn)}</small>
              </>}
            </th>
            <td>{line.sourceKind ? sourceNames[line.sourceKind] ?? sourceName(line.sourceKind) : "—"}
              {line.sourceReferenceId != null && <small>Tham chiếu #{line.sourceReferenceId}</small>}
              {(line.quantity != null || line.rate != null || line.multiplier != null || line.formula) &&
                <details><summary>Chi tiết căn cứ</summary>
                  {line.formula && <p>{line.formula}</p>}
                  <p>Số lượng {line.quantity ?? "—"} · Đơn giá {amount(line.rate)} · Hệ số {line.multiplier ?? "—"}</p>
                </details>}
            </td>
            <td>{amount(line.amount)}</td>
          </tr>
        ))}</tbody>
        {total !== undefined && <tfoot><tr><th colSpan={2} scope="row">Tổng {title.toLowerCase()} đã ghi</th><td>{amount(total)}</td></tr></tfoot>}
      </table></TableScroll></div> : <EmptyState title="Chưa có khoản chi tiết đã lưu"
        description="Tổng đã ghi của phiên hiển thị ở cuối kết quả." />}
    </section>
  );
}
