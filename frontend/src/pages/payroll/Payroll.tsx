import { useState } from "react";
import { useSearchParams } from "react-router-dom";
import { useAuth } from "../../context/AuthContext";
import { PageHeader, Alert, EmptyState, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { Snapshots } from "./Snapshots";
import { Sources } from "./Sources";
import { Payslips } from "./Payslips";
import { Runs } from "./Runs";
import { Inputs } from "./Inputs";
import { Issues } from "./Issues";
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
  const id = routeId(params.get("periodId"));
  const linkedPeriod = opening === "ot" || opening === "ot-reconcile" ? id : undefined;
  const linkedEmployee = routeId(params.get("otEmployeeId"));
  const linkedDetail = routeId(params.get("otDetailId"));
  const [status, filter] = useState(() => params.get("status") === "OPEN" ? "OPEN" : ""),
    [plan, choosePlan] = useState(""),
    [month, chooseMonth] = useState(""),
    [monthFilterKey, resetMonth] = useState(0),
    [search, find] = useState(""),
    [rev, refresh] = useState(0),
    [notice, show] = useState(""),
    [create, open] = useState(false);
  const { data, state } = useData<Period[]>(url, rev);
  const rows = data?.filter(
    (r) =>
      (!status || r.status === status) &&
      (!plan || r.planCode === plan) &&
      (!month || r.startDate.slice(0, 7) === month) &&
      [r.code, r.displayName, r.planCode]
        .join(" ")
        .toLowerCase()
        .includes(search.trim().toLowerCase()),
  );
  const plans = [...new Set(data?.map((r) => r.planCode))].sort();
  const period = data?.find((r) => r.id === id);
  function done(s: string) {
    show(s);
    refresh((n) => n + 1);
  }
  function showPeriod(periodId: number) {
    show("");
    setParams({ periodId: String(periodId) });
    window.scrollTo(0, 0);
  }
  return (
    <div className="page am pr">
      <PageHeader
        title="Quản lý kỳ lương"
        description={period ? "Thông tin kỳ, chính sách và vòng đời." : "Tra cứu kỳ lương theo kế hoạch, tháng và trạng thái."}
      />
      <div className="ws-tools">
        {id ? (
          <button
            className="button button-secondary"
            onClick={() => {
              show("");
              setParams({}, { replace: true });
            }}
          >
            Danh sách kỳ
          </button>
        ) : <h2>Kỳ lương</h2>}
        <button className="button button-secondary" onClick={() => done("")}>
          Tải lại
        </button>
      </div>
      {notice && <Alert type="success">{notice}</Alert>}
      {state}
      {!!id && data && !period && <Alert type="warning">Không tìm thấy kỳ lương trong phạm vi được cấp.</Alert>}
      {!id && <section className="pr-periods" aria-label="Tổng quan kỳ lương">
        <dl className="pr-period-cards">
          <div className="panel"><dt>Kỳ đang mở</dt><dd>{rows?.filter((r) => r.status === "OPEN").length ?? "—"}</dd></div>
          <div className="panel"><dt>Kỳ chờ duyệt</dt><dd>{rows?.filter((r) => r.status === "IN_REVIEW").length ?? "—"}</dd></div>
          <div className="panel"><dt>Tổng thực nhận đã duyệt</dt><dd>—</dd></div>
          <div className="panel"><dt>Còn phải trả</dt><dd>—</dd></div>
        </dl>
        {can("payroll.create_period", organizationScope) && <div>
          <button type="button" className="button button-primary" onClick={() => open(true)}>Tạo kỳ lương</button>
        </div>}
        <div className="panel pr-period-filters" role="group" aria-label="Lọc kỳ lương">
          <label>Kế hoạch lương
            <select aria-label="Kế hoạch lương" value={plan} onChange={(event) => choosePlan(event.target.value)}>
              <option value="">Mọi kế hoạch</option>
              {plans.map((code) => <option value={code} key={code}>{code}</option>)}
            </select>
          </label>
          <label>Tháng lương<DateTimeField key={monthFilterKey} kind="month" onValue={chooseMonth} /></label>
          <label>Trạng thái kỳ
            <select aria-label="Trạng thái kỳ" value={status} onChange={(event) => filter(event.target.value)}>
              <option value="">Mọi trạng thái</option>
              {Object.entries(labels).map(([key, label]) => <option value={key} key={key}>{label}</option>)}
            </select>
          </label>
          <label>Tìm kỳ<input type="search" value={search} placeholder="Tên, mã kỳ hoặc kế hoạch"
            onChange={(event) => find(event.target.value)} /></label>
          <div><button type="button" className="text-button" onClick={() => {
            choosePlan(""); chooseMonth(""); resetMonth((key) => key + 1); filter(""); find("");
          }}>Xóa bộ lọc</button></div>
        </div>
        {rows && (rows.length ? <div className="panel pr-period-table">
          <TableScroll label="Danh sách kỳ lương">
            <table>
              <thead><tr>{["Kỳ lương", "Trạng thái kỳ", "Phiên tính", "Chi trả", "Thao tác"].map((label) =>
                <th key={label} scope="col">{label}</th>)}</tr></thead>
              <tbody>{rows.map((r) => <tr key={r.id}>
                <th scope="row">{r.displayName || r.code}
                  <small>{r.code} · {r.planCode} · {date(r.startDate)} – {date(r.endDate)}</small>
                </th>
                <td>{labels[r.status] ?? r.status}</td>
                <td>{["CALCULATED", "IN_REVIEW", "APPROVED", "CLOSED"].includes(r.status) ? "Tra theo kỳ" : "—"}</td>
                <td>{date(r.payoutTargetDate)}<small>Ngày dự kiến trả</small></td>
                <td><button type="button" className="text-button" onClick={() => showPeriod(r.id)}
                  aria-label={"Chi tiết kỳ " + r.code}>Chi tiết</button></td>
              </tr>)}</tbody>
            </table>
          </TableScroll>
        </div> : <EmptyState title="Không có kỳ lương phù hợp" description="Chọn lại bộ lọc hoặc tạo kỳ nếu có quyền." />)}
        <Alert type="info">Số kỳ phản ánh bộ lọc đang chọn. Ngày dự kiến trả và trạng thái đóng kỳ không xác nhận đã chi trả.</Alert>
      </section>}
      {period && (
        <Detail
          key={period.id}
          ctx={{ period, path: url + "/" + period.id, done }}
          inputsOpen={opening === "inputs"}
          initialTab={opening === "sources" ? "Nguồn dữ liệu" : opening === "snapshots" ? "Bản chụp"
            : opening === "calculation" ? "Tính lương" : opening === "exceptions" ? "Ngoại lệ" : "Thông tin"}
          periods={data ?? []}
          selectInputPeriod={(periodId) => setParams({ periodId: String(periodId), tab: "inputs" })}
          reloadTab={(tab, message) => {
            setParams({ periodId: String(period.id), tab }, { replace: true });
            done(message);
          }}
          overtime={period.id === linkedPeriod && linkedEmployee && linkedDetail
            ? { employee:linkedEmployee,detail:linkedDetail,reconcile:opening === "ot-reconcile" } : undefined}
        />
      )}
      {create && (
        <Create
          close={() => open(false)}
          done={(s, n) => {
            open(false);
            showPeriod(n);
            done(s);
          }}
        />
      )}
    </div>
  );
}
function Detail({ ctx, inputsOpen, initialTab, periods, selectInputPeriod, overtime, reloadTab }: {
  ctx: Context;
  inputsOpen: boolean;
  initialTab: string;
  periods: Period[];
  selectInputPeriod: (id: number) => void;
  overtime?: { employee: number; detail: number; reconcile: boolean };
  reloadTab: (tab: "sources" | "snapshots" | "calculation" | "exceptions", notice: string) => void;
}) {
  const r = ctx.period;
  const { can } = useAuth();
  const canOpenInputs = can("payroll.view_input", nonSelfScopes)
    || (r.status === "OPEN" && can("payroll.import_input", nonSelfScopes));
  const [tab, choose] = useState(overtime ? (overtime.reconcile ? "Tính lương" : "Nguồn dữ liệu")
    : inputsOpen && canOpenInputs ? "Đầu vào" : initialTab);
  const tabs = [
    "Thông tin",
    "Nguồn dữ liệu",
    "Bản chụp",
    "Tính lương",
    ...(can("payroll.view_payslip", nonSelfScopes) ? ["Phiếu lương"] : []),
    ...(canOpenInputs ? ["Đầu vào"] : []),
    "Ngoại lệ",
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
      {tab === "Thông tin" && <Overview ctx={ctx} reviewInputs={() => choose("Nguồn dữ liệu")} />}
      {tab === "Nguồn dữ liệu" && <Sources ctx={ctx} overtime={overtime} showSnapshots={() => choose("Bản chụp")}
        openCalculation={() => choose("Tính lương")} reload={() => reloadTab("sources", "")}
        done={(notice) => reloadTab("snapshots", notice)} />}
      {tab === "Bản chụp" && <Snapshots ctx={ctx} openSources={() => choose("Nguồn dữ liệu")}
        openCalculation={() => choose("Tính lương")} reload={() => reloadTab("snapshots", "")}
        done={(notice) => reloadTab("snapshots", notice)} />}
      {tab === "Phiếu lương" && can("payroll.view_payslip", nonSelfScopes) && (
        <Payslips ctx={ctx} />
      )}
      {tab === "Tính lương" && <Runs ctx={ctx} calculationDone={(notice) => reloadTab("calculation", notice)}
        openIssues={() => choose("Ngoại lệ")}
        reconciliationEmployee={overtime?.reconcile ? overtime.employee : undefined} />}
      {tab === "Đầu vào" && canOpenInputs && <Inputs ctx={ctx} periods={periods} selectPeriod={selectInputPeriod} />}
      {tab === "Ngoại lệ" && <Issues ctx={{ ...ctx, done: (notice) => reloadTab("exceptions", notice) }}
        openSources={() => choose("Nguồn dữ liệu")} />}
    </section>
  );
}
