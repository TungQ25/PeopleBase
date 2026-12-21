import { useRef, useState, type ReactNode } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert } from "../../components/Common";
import {
  canExportPayrollReport,
  organizationScope,
} from "../../routes/permissions";
import { displayValue } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import { url, labels, money, type Period } from "../payroll/model";
import { names } from "../payroll-policies/model";
import { Download } from "../payroll/Download";
import { EmptyReport, ReportContext, ReportPending } from "./ReportState";
import { positiveId, reports, type PayrollKind, type ReportScope } from "./reportModel";
type Criteria = { period: number; employee: number | null; purpose: string; revision: number };
type Component = { component: string; direction: string; amount: number };
type Totals = {
  gross: number;
  deductions: number;
  net: number;
  outstanding: number;
};
type Report = {
  header: {
    periodId: number;
    periodCode: string;
    month: string;
    runVersion: number;
    snapshotVersion: number;
    currency: string;
  };
  filteredEmployeeId: number | null;
  totals: Totals & { employees: number };
  componentTotals: Component[];
  employees: (Totals & {
    employeeId: number;
    employeeCode: string;
    payslipId: number;
    settlementStatus: string;
    components: Component[];
    confirmedDeductions: {
      bhxh: number;
      bhyt: number;
      bhtn: number;
      pit: number;
    };
  })[];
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
  const [pages, page] = useState<number[]>([]);
  const path = url + "/" + q.period + "/report";
  const params =
    "?purpose=" +
    encodeURIComponent(q.purpose) +
    (q.employee ? "&employeeId=" + q.employee : "");
  const result = useData<Report>(
    path + params + (pages.length ? "&afterEmployeeId=" + pages.at(-1) : ""),
  );
  const { data } = result;
  if (!data) return <ReportPending source={reports[kind].source} failed={result.failed} status={result.errorStatus} state={result.state} />;
  const { header: h, totals: t } = data;
  if (
    h.periodId !== q.period ||
    (data.filteredEmployeeId ?? null) !== q.employee ||
    h.currency !== "VND" ||
    (q.employee != null && data.employees.some(row => row.employeeId !== q.employee))
  )
    return <Alert>Phạm vi hoặc tiền tệ không khớp. Tra cứu lại.</Alert>;
  const scope = q.employee ? "Nhân viên #" + q.employee : "Run được chọn của kỳ";
  const detail = kind === "payrollBreakdown";
  return (
    <>
      <ReportContext period={h.periodCode + " · " + displayValue(h.month, "month")} scope={scope}
        source={`Lần tính v${h.runVersion} · Bản chụp v${h.snapshotVersion}`}
        status={t.employees ? "Nguồn đã duyệt" : "Không có kết quả"} />
      {!t.employees ? (
        <EmptyReport />
      ) : (
        <>
          <p>{t.employees} nhân viên có phiếu lương trong phạm vi báo cáo</p>
          <Amounts t={t} />
          <Lines rows={data.componentTotals} />
          {canExportPayrollReport(account?.grants) && (
            <div>
              <Download
                workbook
                path={
                  path +
                  "/export" +
                  params +
                  "&expectedRunVersion=" +
                  h.runVersion
                }
              />
              <small>
                Xuất toàn bộ kết quả theo bộ lọc hiển thị, gồm cả các trang
                khác.
              </small>
            </div>
          )}
          {detail && <><h3>Chi tiết theo nhân viên</h3>
          {data.employees.map((e) => (
            <article key={e.employeeId} className="pr-box">
              <strong>
                {e.employeeCode} · NV #{e.employeeId} · Phiếu #{e.payslipId} ·{" "}
                {e.settlementStatus}
              </strong>
              <Amounts t={e} />
              <p>
                BHXH {money(e.confirmedDeductions.bhxh)} · BHYT{" "}
                {money(e.confirmedDeductions.bhyt)} · BHTN{" "}
                {money(e.confirmedDeductions.bhtn)} · Thuế TNCN{" "}
                {money(e.confirmedDeductions.pit)}
              </p>
              <Lines rows={e.components} />
            </article>
          ))}
          <div className="ws-tools">
            {!!pages.length && (
              <button
                className="text-button"
                onClick={() => page(pages.slice(0, -1))}
              >
                Trang trước
              </button>
            )}
            {data.nextAfterEmployeeId && (
              <button
                className="text-button"
                onClick={() => page([...pages, data.nextAfterEmployeeId!])}
              >
                Trang sau
              </button>
            )}
          </div></>}
        </>
      )}
    </>
  );
}
function Amounts({ t }: { t: Totals }) {
  return (
    <div className="summary-grid">
      <div>
        Thu nhập<strong>{money(t.gross)}</strong>
      </div>
      <div>
        Khấu trừ<strong>{money(t.deductions)}</strong>
      </div>
      <div>
        Thực nhận<strong>{money(t.net)}</strong>
      </div>
      <div>
        Còn phải trả<strong>{money(t.outstanding)}</strong>
      </div>
    </div>
  );
}
function Lines({ rows }: { rows: Component[] }) {
  return (
    <details>
      <summary>Phân tích theo thành phần</summary>
      {rows.map((x) => (
        <p key={x.direction + x.component}>
          {names[x.component] ?? x.component} · {x.direction} ·{" "}
          {money(x.amount)}
        </p>
      ))}
    </details>
  );
}
