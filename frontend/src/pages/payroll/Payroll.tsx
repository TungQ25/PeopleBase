import { useState } from "react";
import { useSearchParams } from "react-router-dom";
import { useAuth } from "../../context/AuthContext";
import { PageHeader, Alert } from "../../components/Common";
import { Import } from "./Import";
import { Snapshots } from "./Snapshots";
import { Sources } from "./Sources";
import { Payslips } from "./Payslips";
import { Runs } from "./Runs";
import { Inputs } from "./Inputs";
import { nonSelfScopes, organizationScope } from "../../routes/permissions";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { url, labels, type Period, type Context } from "./model";
import { Create, Overview } from "./Periods";
import { routeId } from "../overtime/outcomeData";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "./payroll.css";
export default function Payroll() {
  const { account } = useAuth();
  return (
    <List
      key={JSON.stringify([
        account?.accountId,
        account?.grants,
        account?.employeeId,
      ])}
    />
  );
}
function List() {
  const { can } = useAuth();
  const [params,setParams] = useSearchParams();
  const opening = params.get("tab");
  const linkedPeriod = opening === "ot" || opening === "ot-reconcile" ? routeId(params.get("periodId")) : undefined;
  const linkedEmployee = routeId(params.get("otEmployeeId"));
  const linkedDetail = routeId(params.get("otDetailId"));
  const [id, set] = useState(linkedPeriod ?? 0),
    [status, filter] = useState(""),
    [search, find] = useState(""),
    [rev, refresh] = useState(0),
    [notice, show] = useState(""),
    [create, open] = useState(false);
  const { data, state } = useData<Period[]>(url, rev);
  const rows = data?.filter(
    (r) =>
      (!status || r.status === status) &&
      [r.code, r.displayName, r.planCode]
        .join(" ")
        .toLowerCase()
        .includes(search.trim().toLowerCase()),
  );
  const period = data?.find((r) => r.id === id);
  function done(s: string) {
    show(s);
    refresh((n) => n + 1);
  }
  return (
    <div className="page am pr">
      <PageHeader
        title="Quản lý kỳ lương"
        description="Kiểm tra đầu vào, nguồn dữ liệu và phiên bản khóa theo kỳ."
      />
      <div className="ws-tools">
        {id !== 0 ? (
          <button
            className="button button-secondary"
            onClick={() => {
              set(0);
              show("");
              if (linkedPeriod) setParams({}, { replace:true });
            }}
          >
            Danh sách kỳ
          </button>
        ) : (
          <>
            <label>
              Tìm kỳ
              <input
                type="search"
                value={search}
                placeholder="Tên, mã kỳ hoặc kế hoạch"
                onChange={(e) => find(e.target.value)}
              />
            </label>
            <label>
              Trạng thái
              <select value={status} onChange={(e) => filter(e.target.value)}>
                <option value="">Tất cả</option>
                {Object.entries(labels).map(([k, v]) => (
                  <option value={k} key={k}>
                    {v}
                  </option>
                ))}
              </select>
            </label>
            {can("payroll.create_period", organizationScope) && (
              <button
                className="button button-primary"
                onClick={() => open(true)}
              >
                Tạo kỳ lương
              </button>
            )}
          </>
        )}
        <button className="button button-secondary" onClick={() => done("")}>
          Tải lại
        </button>
      </div>
      {notice && <Alert type="success">{notice}</Alert>}
      {state}
      {!!id && data && !period && <Alert type="warning">Không tìm thấy kỳ lương trong phạm vi được cấp.</Alert>}
      {!id && rows && (
        <section className="panel ws-panel">
          {!rows.length && <p>Chưa có kỳ phù hợp.</p>}
          {rows.map((r) => (
            <div key={r.id} className="pr-row">
              <div>
                <strong>{r.displayName || r.code}</strong>
                <small>
                  {r.code} · {r.planCode}
                </small>
              </div>
              <span>
                {date(r.startDate)} – {date(r.endDate)}
              </span>
              <span>{labels[r.status]}</span>
              <button
                className="text-button"
                onClick={() => {
                  set(r.id);
                  show("");
                }}
              >
                Chi tiết
              </button>
            </div>
          ))}
        </section>
      )}
      {period && (
        <Detail
          key={period.id}
          ctx={{ period, path: url + "/" + period.id, done }}
          overtime={period.id === linkedPeriod && linkedEmployee && linkedDetail
            ? { employee:linkedEmployee,detail:linkedDetail,reconcile:opening === "ot-reconcile" } : undefined}
        />
      )}
      {create && (
        <Create
          close={() => open(false)}
          done={(s, n) => {
            open(false);
            set(n);
            done(s);
          }}
        />
      )}
    </div>
  );
}
function Detail({ ctx, overtime }: { ctx: Context; overtime?: { employee: number; detail: number; reconcile: boolean } }) {
  const r = ctx.period;
  const { can } = useAuth();
  const [tab, choose] = useState(overtime ? (overtime.reconcile ? "Tính lương" : "Nguồn dữ liệu") : "Thông tin");
  const tabs = [
    "Thông tin",
    "Nguồn dữ liệu",
    "Bản chụp",
    "Tính lương",
    ...(can("payroll.view_payslip", nonSelfScopes) ? ["Phiếu lương"] : []),
    ...(r.status === "OPEN" && can("payroll.import_input", nonSelfScopes)
      ? ["Nhập Excel"]
      : []),
    ...(can("payroll.view_input", nonSelfScopes) ? ["Đầu vào"] : []),
  ];
  return (
    <section className="panel ws-panel">
      <h2>
        {r.displayName || r.code} · {labels[r.status]}
      </h2>
      <div className="summary-grid">
        <div>
          Kỳ #{r.id}
          <strong>{r.code}</strong>
        </div>
        <div>
          Kế hoạch
          <strong>
            {r.planCode} · v{r.policyVersionNo}
          </strong>
        </div>
        <div>
          Thời gian
          <strong>
            {date(r.startDate)} – {date(r.endDate)}
          </strong>
        </div>
        <div>
          Dự kiến trả<strong>{date(r.payoutTargetDate)}</strong>
        </div>
      </div>
      <nav className="page-tabs" aria-label="Chi tiết kỳ lương">
        {tabs.map((t) => (
          <button
            key={t}
            aria-pressed={t === tab}
            onClick={() => choose(t)}
          >
            {t}
          </button>
        ))}
      </nav>
      {tab === "Thông tin" && <Overview ctx={ctx} />}
      {tab === "Nhập Excel" && <Import ctx={ctx} />}
      {tab === "Nguồn dữ liệu" && <Sources ctx={ctx} overtime={overtime} />}
      {tab === "Bản chụp" && <Snapshots ctx={ctx} />}
      {tab === "Phiếu lương" && can("payroll.view_payslip", nonSelfScopes) && (
        <Payslips ctx={ctx} />
      )}
      {tab === "Tính lương" && <Runs ctx={ctx} reconciliationEmployee={overtime?.reconcile ? overtime.employee : undefined} />}
      {tab === "Đầu vào" && <Inputs ctx={ctx} />}
    </section>
  );
}
