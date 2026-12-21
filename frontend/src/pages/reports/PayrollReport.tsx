import { useRef, useState, type ReactNode } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert, Modal, Pagination, TableScroll } from "../../components/Common";
import {
  canExportPayrollReport,
  organizationScope,
} from "../../routes/permissions";
import { displayValue, timestamp } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import { url, labels, money, type Period } from "../payroll/model";
import { names } from "../payroll-policies/model";
import { PayrollExportReview } from "./PayrollExportReview";
import { PayslipSource } from "../payroll/PayslipSource";
import type { Detail } from "../payroll/Slip";
import { settlementLabels } from "../payroll/payslipManagement";
import { matchesReportPayslip, sameReportRun, type Component, type Deductions, type ReportEmployee, type ReportHeader, type Totals } from "./payrollReportModel";
import { EmptyReport, ReportContext, ReportPending } from "./ReportState";
import { positiveId, reports, type PayrollKind, type ReportScope } from "./reportModel";
type Criteria = { period: number; employee: number | null; purpose: string; revision: number };
type Report = {
  header: ReportHeader;
  filteredEmployeeId: number | null;
  totals: Totals & { employees: number };
  componentTotals: Component[];
  confirmedDeductionTotals: Deductions | null;
  paidReconciled: number | null;
  observedAt: string;
  employees: ReportEmployee[];
  nextAfterEmployeeId: number | null;
};

export function PayrollReport({ kind, scope, employeeField }: {
  kind: PayrollKind; scope: ReportScope; employeeField: (invalidate: () => void) => ReactNode;
}) {
  const { can } = useAuth();
  const list = can("payroll.view", organizationScope);
  const { state, data, failed } = useData<Period[]>(list ? url : null);
  const loadingPeriods = list && !data && !failed;
  const [query, set] = useState<Criteria>();
  const [error, fail] = useState("");
  const revision = useRef(0);
  function invalidate() { set(undefined); fail(""); }
  return (
    <>
      {state}
      <form
        className="report-filters report-query"
        onChange={invalidate}
        onSubmit={(e) => {
          e.preventDefault();
          const f = new FormData(e.currentTarget);
          const period = positiveId(String(f.get("period") ?? ""));
          const employee = scope === "employee" ? positiveId(String(f.get("employee") ?? "")) : null;
          const purpose = String(f.get("purpose") ?? "").trim();
          invalidate();
          if (period == null || scope === "employee" && employee == null || !purpose) {
            fail("Chọn kỳ, nhân viên nếu áp dụng và nhập mục đích tra cứu hợp lệ.");
            return;
          }
          set({ period, employee, purpose, revision: ++revision.current });
        }}
      >
        <label htmlFor="report-period">
          Kỳ lương
          {data || loadingPeriods ? (
            <select id="report-period" aria-label="Kỳ lương" disabled={loadingPeriods} required name="period" defaultValue="">
              <option value="">{loadingPeriods ? "Đang tải kỳ lương…" : "Chọn kỳ"}</option>
              {data?.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.code} · {labels[p.status]}
                </option>
              ))}
            </select>
          ) : (
            <input
              id="report-period"
              name="period"
              placeholder="ID kỳ"
              required
              type="number"
              min="1"
              max={Number.MAX_SAFE_INTEGER}
              step="1"
            />
          )}
        </label>
        {scope === "employee" && employeeField(invalidate)}
        <label>
          Mục đích tra cứu
          <input name="purpose" required maxLength={2000} />
        </label>
        <button className="button button-primary" disabled={loadingPeriods}>Xem báo cáo</button>
      </form>
      <p className="report-note">Nguồn báo cáo là lần tính đầy đủ đã duyệt và được chọn.</p>
      {error && <Alert>{error}</Alert>}
      {query ? <Results key={query.revision} q={query} kind={kind} /> : (
        <ReportContext period="Chưa chọn" scope={scope === "period" ? "Toàn kỳ trong phạm vi được cấp" : "Theo nhân viên"}
          source={reports[kind].source} status="Chưa tra cứu" />
      )}
    </>
  );
}
function Results({ q, kind }: { q: Criteria; kind: PayrollKind }) {
  const { account } = useAuth();
  const [pages, turn] = useState<{ header: ReportHeader; cursors: number[] }>();
  const [selected, choose] = useState<ReportEmployee>();
  const [reviewing, review] = useState(false);
  const path = url + "/" + q.period + "/report";
  const params = new URLSearchParams({ purpose: q.purpose });
  if (q.employee != null) params.set("employeeId", String(q.employee));
  const cursor = pages?.cursors.at(-1);
  const result = useData<Report>(path + "?" + params + (cursor ? "&afterEmployeeId=" + cursor : ""));
  const { data } = result;
  if (!data) return <ReportPending source={reports[kind].source} failed={result.failed} status={result.errorStatus} state={result.state} />;
  const { header: h, totals: t } = data;
  if (h.periodId !== q.period || (data.filteredEmployeeId ?? null) !== q.employee || h.currency !== "VND"
    || (q.employee != null && data.employees.some(row => row.employeeId !== q.employee))
    || (pages && !sameReportRun(pages.header, h))) {
    return <Alert>Phạm vi, phiên nguồn hoặc tiền tệ đã thay đổi. Tra cứu lại.</Alert>;
  }

  const scope = q.employee ? "Nhân viên #" + q.employee : "Lần tính được chọn của kỳ";
  const detail = kind === "payrollBreakdown";
  return (
    <>
      <ReportContext period={h.periodCode + " · " + displayValue(h.month, "month")} scope={scope}
        source={`Lần tính v${h.runVersion} · Bản chụp v${h.snapshotVersion}`}
        status={t.employees ? "Nguồn đã duyệt" : "Không có kết quả"} />
      {!t.employees ? <EmptyReport /> : (
        <>
          {detail ? <Breakdown totals={t} components={data.componentTotals} confirmed={data.confirmedDeductionTotals} />
            : <Summary totals={t} paid={data.paidReconciled} />}
          <p className="report-note">Nguồn kỳ {h.periodCode} · Lần tính #{h.runId} v{h.runVersion} · Bản chụp v{h.snapshotVersion}
            {" | Ghi nhận lúc "}{timestamp(data.observedAt)} · {t.employees} nhân viên · {h.currency}</p>
          {canExportPayrollReport(account?.grants) && (
            <div>
              <button type="button" className="button button-secondary" onClick={() => review(true)}>Rà soát xuất báo cáo</button>
              {reviewing && <PayrollExportReview path={path} header={h} employee={q.employee} kind={kind}
                readPurpose={q.purpose} close={() => review(false)} />}
            </div>
          )}
          {detail && (
            <>
              <h3>Chi tiết theo nhân viên</h3>
              {!data.employees.length ? <p>Chưa có dòng nhân viên đủ căn cứ trên trang này.</p> : (
                <div className="report-table"><TableScroll label="Nhân viên trong báo cáo lương">
                  <table>
                    <thead><tr><th scope="col">Nhân viên / Phiếu</th><th scope="col">Tổng thu nhập</th>
                      <th scope="col">Khấu trừ</th><th scope="col">Thực nhận</th><th scope="col">Thanh toán</th>
                      <th scope="col">Chi tiết</th></tr></thead>
                    <tbody>{data.employees.map(row => (
                      <tr key={row.employeeId}>
                        <th scope="row">{row.employeeCode}<small>Phiếu #{row.payslipId}</small></th>
                        <td>{money(row.gross)}</td><td>{money(row.deductions)}</td><td>{money(row.net)}</td>
                        <td>{settlementLabels[row.settlementStatus] ?? (row.settlementStatus === "ZERO_BALANCE_SETTLED"
                          ? "Đã tất toán số dư 0" : "Chưa xác định")}</td>
                        <td><button type="button" className="text-button" onClick={() => choose(row)}
                          aria-label={"Đối chiếu phiếu #" + row.payslipId}>Đối chiếu</button></td>
                      </tr>
                    ))}</tbody>
                  </table>
                </TableScroll></div>
              )}
              {(cursor || data.nextAfterEmployeeId) && <Pagination label="Phân trang nhân viên báo cáo lương"
                onPrevious={pages?.cursors.length ? () => turn({ header: h, cursors: pages.cursors.slice(0, -1) }) : undefined}
                onNext={data.nextAfterEmployeeId ? () => turn({ header: h, cursors: [...(pages?.cursors ?? []), data.nextAfterEmployeeId!] }) : undefined}>
                Trang {(pages?.cursors.length ?? 0) + 1}
              </Pagination>}
              {selected && <EmployeeDetail header={h} row={selected} purpose={q.purpose} close={() => choose(undefined)} />}
            </>
          )}
        </>
      )}
    </>
  );
}

const amount = (value: number | null) => value == null ? "—" : money(value);

function Summary({ totals, paid }: { totals: Totals; paid: number | null }) {
  const rows = [
    { name: "Tổng thu nhập", value: totals.gross, basis: "Các khoản thu nhập trong kết quả đã duyệt" },
    { name: "Tổng khấu trừ", value: totals.deductions, basis: "Các khoản khấu trừ trong bản chụp đã khóa" },
    { name: "Thực nhận", value: totals.net, basis: "Tổng thu nhập trừ tổng khấu trừ" },
    { name: "Đã trả theo đối soát", value: paid, basis: "Số đã đối soát sau khi trừ các khoản đảo" },
    { name: "Còn phải trả", value: totals.outstanding, basis: "Dư công nợ từ đối soát thanh toán" },
  ];
  return (
    <>
      <dl className="report-context report-metrics report-metrics-three" aria-label="Chỉ số lương đã duyệt">
        {rows.slice(0, 3).map(row => <div key={row.name}><dt>{row.name}</dt><dd>{amount(row.value)}</dd></div>)}
      </dl>
      <div className="report-table"><TableScroll label="Tổng hợp lương và đối soát">
        <table>
          <thead><tr><th scope="col">Nguồn số liệu</th><th scope="col">Số tiền (VND)</th><th scope="col">Căn cứ</th></tr></thead>
          <tbody>{rows.map(row => <tr key={row.name}><th scope="row">{row.name}</th>
            <td>{amount(row.value)}</td><td>{row.basis}</td></tr>)}</tbody>
        </table>
      </TableScroll></div>
    </>
  );
}

function Breakdown({ totals, components, confirmed }: {
  totals: Totals; components: Component[]; confirmed: Deductions | null;
}) {
  const earnings = components.filter(line => line.direction === "EARNING");
  const deductions = components.filter(line => line.direction === "DEDUCTION");
  return (
    <>
      <ComponentTable title="Các khoản thu nhập" rows={earnings} totals={[["Tổng thu nhập", totals.gross]]} />
      <ComponentTable title="Các khoản khấu trừ" rows={deductions} confirmed={confirmed}
        totals={[["Tổng khấu trừ", totals.deductions], ["Thực nhận", totals.net]]} />
    </>
  );
}

function ComponentTable({ title, rows, totals, confirmed }: {
  title: string; rows: Component[]; totals: [string, number][]; confirmed?: Deductions | null;
}) {
  return (
    <div className="report-payroll-table"><h3>{title}</h3>
      <TableScroll label={title}>
        <table>
          <thead><tr><th scope="col">Khoản lương</th><th scope="col">Số tiền (VND)</th></tr></thead>
          <tbody>{rows.map(line => <tr key={line.component}>
            <th scope="row">{names[line.component] ?? line.component}
              {line.component === "EMPLOYEE_INSURANCE" && confirmed && <small>
                BHXH {amount(confirmed.bhxh)} · BHYT {amount(confirmed.bhyt)} · BHTN {amount(confirmed.bhtn)}
              </small>}</th>
            <td>{amount(line.amount)}</td>
          </tr>)}</tbody>
          <tfoot>{totals.map(([name, value]) => <tr key={name}><th scope="row">{name}</th><td>{amount(value)}</td></tr>)}</tfoot>
        </table>
      </TableScroll>
    </div>
  );
}

function EmployeeDetail({ header, row, purpose, close }: {
  header: ReportHeader; row: ReportEmployee; purpose: string; close: () => void;
}) {
  const employeePath = url + "/" + header.periodId + "/employees/" + row.employeeId + "/payslips/" + header.runVersion;
  const params = "?" + new URLSearchParams({ purpose });
  const { data, state, errorStatus } = useData<Detail>(employeePath + params);
  const verified = data && data.currency === header.currency && matchesReportPayslip(header, row, data.version);
  return (
    <Modal title={"Đối chiếu phiếu #" + row.payslipId} containerClassName="report-source-dialog" onClose={close}>
      <div className="report-ot-dialog-body">
        <p>{row.employeeCode} · {header.periodCode} · Lần tính v{header.runVersion} · Bản chụp v{header.snapshotVersion}</p>
        {errorStatus === 403 ? <Alert>Bạn chưa có quyền xem chi tiết phiếu này.</Alert> : state}
        {data && (verified ? (
          <div className="report-table"><TableScroll label="Khoản tính và nguồn đã khóa">
            <table>
              <thead><tr><th scope="col">Khoản tính</th><th scope="col">Số tiền (VND)</th><th scope="col">Căn cứ và nguồn</th></tr></thead>
              <tbody>{data.items.map(item => <tr key={item.id}>
                <th scope="row">{names[item.component] ?? item.component}
                  <small>{item.direction === "DEDUCTION" ? "Khấu trừ" : "Thu nhập"}</small></th>
                <td>{amount(item.amount)}</td>
                <td>{item.formula && <p>{item.formula}</p>}
                  <PayslipSource path={employeePath + "/sources/" + item.sourceReferenceId + params}
                    reference={item.sourceReferenceId} expectedKind={item.sourceKind} /></td>
              </tr>)}</tbody>
            </table>
          </TableScroll></div>
        ) : <Alert>Phiếu hoặc phiên nguồn không khớp báo cáo đã duyệt.</Alert>)}
        <button type="button" className="button button-secondary" onClick={close}>Đóng đối chiếu</button>
      </div>
    </Modal>
  );
}
