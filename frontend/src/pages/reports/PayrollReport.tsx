import { useState } from "react";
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
type Criteria = { period: number; employee: number | null; purpose: string };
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
export function PayrollReport() {
  const { can } = useAuth();
  const list = can("payroll.view", organizationScope);
  const { state, data } = useData<Period[]>(list ? url : null);
  const [query, set] = useState<Criteria>(),
    [rev, reload] = useState(0);
  return (
    <>
      {state}
      <form
        className="ws-tools"
        onSubmit={(e) => {
          e.preventDefault();
          const f = new FormData(e.currentTarget);
          set({
            period: Number(f.get("period")),
            employee: Number(f.get("employee")) || null,
            purpose: String(f.get("purpose")).trim(),
          });
          reload(rev + 1);
        }}
      >
        <label>
          Kỳ lương
          {data ? (
            <select required name="period" defaultValue="">
              <option value="">Chọn kỳ</option>
              {data.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.code} · {labels[p.status]}
                </option>
              ))}
            </select>
          ) : (
            <input
              name="period"
              placeholder="ID kỳ"
              required
              type="number"
              min="1"
              max={Number.MAX_SAFE_INTEGER}
            />
          )}
        </label>
        <label>
          ID nhân viên (tùy chọn)
          <input
            name="employee"
            type="number"
            min="1"
            max={Number.MAX_SAFE_INTEGER}
          />
        </label>
        <label>
          Mục đích tra cứu và xuất
          <input name="purpose" required pattern=".*\S.*" maxLength={2000} />
        </label>
        <button className="button button-primary">Xem báo cáo</button>
      </form>
      <p>
        Chỉ lấy lần tính đã duyệt và được chọn. Để trống nhân viên nếu có quyền
        xem toàn kỳ.
      </p>
      {query && <Results key={rev} q={query} />}
    </>
  );
}
function Results({ q }: { q: Criteria }) {
  const { account } = useAuth();
  const [pages, page] = useState<number[]>([]);
  const path = url + "/" + q.period + "/report";
  const params =
    "?purpose=" +
    encodeURIComponent(q.purpose) +
    (q.employee ? "&employeeId=" + q.employee : "");
  const { data, state } = useData<Report>(
    path + params + (pages.length ? "&afterEmployeeId=" + pages.at(-1) : ""),
  );
  if (!data) return state;
  const { header: h, totals: t } = data;
  if (
    h.periodId !== q.period ||
    (data.filteredEmployeeId ?? null) !== q.employee ||
    h.currency !== "VND"
  )
    return <Alert>Phạm vi hoặc tiền tệ không khớp. Tra cứu lại.</Alert>;
  return (
    <>
      <h3>
        {h.periodCode} · {displayValue(h.month, "month")} · Lần tính v
        {h.runVersion} · Bản chụp v{h.snapshotVersion}
      </h3>
      <p>
        {q.employee ? "Nhân viên #" + q.employee : "Toàn kỳ"} · {t.employees}{" "}
        nhân viên
      </p>
      {!t.employees ? (
        <p>Không có phiếu lương trong phạm vi này.</p>
      ) : (
        <>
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
          <h3>Chi tiết theo nhân viên</h3>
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
          </div>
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
