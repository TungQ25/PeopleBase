import { useRef, useState, type ReactNode } from "react";
import { useSearchParams } from "react-router-dom";
import { useAuth } from "../../context/AuthContext";
import { Alert, PageHeader, Pagination } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { nonSelfScopes, organizationScope, hasGrant } from "../../routes/permissions";
import type { EmployeeDirectory } from "../../types";
import { useData } from "../my-attendance/data";
import { PayrollReport } from "./PayrollReport";
import { ReportContext } from "./ReportState";
import { Work } from "./Work";
import { FinanceReportPanel } from "./FinanceReport";
import { canReadFinanceReport, canReadFinanceAdjustmentReport } from "./financeReportModel";
import { FinanceAdjustmentReportPanel } from "./FinanceAdjustmentReport";
import { PeopleReportPanel } from "./PeopleReport";
import { canReadPeopleReport, canReadContractReport, canReadMovementReport, canReadKPIReport } from "./peopleReportModel";
import { MovementReportPanel } from "./MovementReport";
import { KPIReportPanel } from "./KPIReport";
import { availableReports, isPayroll, positiveId, reports, workRange, type Kind, type ReportScope, type WorkKind } from "./reportModel";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "../payroll/payroll.css";
import "./reports.css";

export default function Reports() {
  const { account } = useAuth();
  const allowed = availableReports(account?.grants);
  const finance = canReadFinanceReport(account?.grants);
  const adjustment = canReadFinanceAdjustmentReport(account?.grants);
  const hr = canReadPeopleReport(account?.grants), contract = canReadContractReport(account?.grants);
  const movement = canReadMovementReport(account?.grants), kpi = canReadKPIReport(account?.grants);
  const context = JSON.stringify([account?.accountId, account?.grants]);
  return (
    <div className="page am pr report-page">
      <PageHeader title="Báo cáo và phân tích" description="Tra cứu báo cáo nhân sự, hợp đồng, KPI, công, phép, lương và Tài chính theo quyền được cấp." />
      {(hr || contract || movement || kpi) && <Dev1ReportWorkspace key={context} allowed={{ people: hr, contracts: contract, movement, kpi }} />}
      {finance && <FinanceReportPanel key={JSON.stringify([account?.accountId, account?.grants])} />}
      {adjustment && <FinanceAdjustmentReportPanel key={JSON.stringify([account?.accountId, account?.grants])} />}
      {allowed.length ? (
        <Workspace key={JSON.stringify([account?.accountId, account?.grants])} allowed={allowed} />
      ) : !finance && !adjustment && !hr && !contract && !movement && !kpi && <Alert>Tài khoản hiện tại chưa có quyền xem báo cáo.</Alert>}
    </div>
  );
}

function Dev1ReportWorkspace({ allowed }: { allowed: Record<"people" | "contracts" | "movement" | "kpi", boolean> }) {
  const [params, setParams] = useSearchParams();const selected = params.get("report");
  const choices = [["people", "Nhân sự", "Nhân sự hiện tại và số lượng theo ngày"], ["contracts", "Hợp đồng", "Trạng thái và thời hạn hợp đồng"],
    ["movement", "Biến động", "Sự kiện thực tế trong kỳ được chọn"], ["kpi", "KPI và thưởng", "Giao KPI, kết quả đã khóa và phê duyệt thưởng"]] as const;
  return <>
    <section className="report-category-section" aria-label="Báo cáo nhân sự, hợp đồng và KPI"><h2>Nhân sự, hợp đồng và KPI</h2><div className="report-categories">
      {choices.filter(([key]) => allowed[key]).map(([key, title, description]) => <button type="button" key={key} aria-pressed={selected === key} onClick={() => setParams({ report: key })}>
        <strong>{title}</strong><span>{description}</span></button>)}
    </div></section>
    {selected === "people" && allowed.people ? <PeopleReportPanel kind="people" key={params.toString()} />
      : selected === "contracts" && allowed.contracts ? <PeopleReportPanel kind="contracts" key={params.toString()} />
        : selected === "movement" && allowed.movement ? <MovementReportPanel /> : selected === "kpi" && allowed.kpi ? <KPIReportPanel />
          : <ReportContext period="Chọn báo cáo" scope="Theo quyền nguồn được cấp" source="Chưa truy vấn" status="Chưa chọn báo cáo" />}
  </>;
}

function Workspace({ allowed }: { allowed: Kind[] }) {
  const { account, can } = useAuth();
  const [kind, setKind] = useState<Kind>();
  const [scope, setScope] = useState<ReportScope>("employee");
  const [department, setDepartment] = useState("");
  const [team, setTeam] = useState("");
  const directoryGranted = can("employee.view", nonSelfScopes);
  const directoryEnabled = Boolean(kind) && scope === "employee" && directoryGranted;
  const { data: directory, failed } = useData<EmployeeDirectory>(directoryEnabled ? "/api/employees" : null);
  const departments = new Map(directory?.units.map(unit => [unit.departmentId, unit.departmentName]));
  const teams = directory?.units.filter(unit => unit.teamId != null && (!department || Number(department) === unit.departmentId)) ?? [];
  const organizationFilter = scope === "employee" && Boolean(department || team);

  function choose(candidate: string) {
    const option = allowed.find(report => report === candidate);
    if (option === kind) return;
    setKind(option);
    setDepartment("");
    setTeam("");
    setScope(option && isPayroll(option) && ["payroll.view", "payroll.view_report", "payroll.view_payslip"]
      .every(permission => hasGrant(account?.grants, permission, organizationScope)) ? "period" : "employee");
  }

  function changeScope(value: string) {
    setScope(value === "period" ? "period" : "employee");
    setDepartment("");
    setTeam("");
  }

  const workspaceKey = JSON.stringify([kind, scope, department, team]);
  return (
    <>
      <div className="report-filters" aria-label="Bộ lọc báo cáo" role="group">
        <label htmlFor="report-kind">Loại báo cáo
          <select id="report-kind" aria-label="Loại báo cáo" value={kind ?? ""} onChange={event => choose(event.target.value)}>
            <option value="">Chọn báo cáo</option>
            {allowed.map(report => <option key={report} value={report}>{reports[report].title}</option>)}
          </select>
        </label>
        <label htmlFor="report-department">Phòng ban hiện tại
          <select id="report-department" aria-label="Phòng ban hiện tại" disabled={!directoryEnabled || !departments.size}
            value={department} onChange={event => { setDepartment(event.target.value); setTeam(""); }}>
            <option value="">Phòng ban được xem</option>
            {[...departments].map(([id, name]) => <option key={id} value={id}>{name}</option>)}
          </select>
        </label>
        <label htmlFor="report-team">Nhóm hiện tại
          <select id="report-team" aria-label="Nhóm hiện tại" disabled={!directoryEnabled || !teams.length}
            value={team} onChange={event => setTeam(event.target.value)}>
            <option value="">Nhóm được xem</option>
            {teams.map(unit => <option key={unit.teamId} value={unit.teamId!}>{unit.teamName}</option>)}
          </select>
        </label>
        <label htmlFor="report-scope">Phạm vi truy vấn
          <select id="report-scope" aria-label="Phạm vi truy vấn" value={kind ? scope : ""} disabled={!kind || !isPayroll(kind)}
            onChange={event => changeScope(event.target.value)}>
            {!kind && <option value="">Theo quyền được cấp</option>}
            <option value="employee">Theo nhân viên</option>
            {kind && isPayroll(kind) && <option value="period">Toàn kỳ trong phạm vi được cấp</option>}
          </select>
        </label>
      </div>
      {kind && scope === "employee" && (
        <p className="report-note">
          {failed ? "Danh bạ hiện không tải được. Có thể tra cứu bằng ID nhân viên." : directoryEnabled
            ? "Phòng ban và nhóm hiện tại dùng để chọn nhân viên. Phạm vi dữ liệu theo quyền tại nguồn báo cáo."
            : "Tra cứu bằng ID nhân viên trong phạm vi được cấp."}
        </p>
      )}
      {!kind && <ReportContext period="Theo từng báo cáo" scope="Theo quyền được cấp" source="—" status="Chưa chọn báo cáo" />}
      <section className="report-category-section" aria-label="Danh mục báo cáo">
        <h2>Danh mục báo cáo</h2>
        <div className="report-categories">
          {allowed.map(report => (
            <button type="button" key={report} aria-pressed={kind === report} onClick={() => choose(report)}>
              <strong>{reports[report].title}</strong>
              <span>{isPayroll(report) ? "Dữ liệu lương theo quyền xem tiền" : reports[report].source}</span>
            </button>
          ))}
        </div>
      </section>
      {kind && (
        <section className="panel ws-panel report-workspace" aria-label={reports[kind].title} key={workspaceKey}>
          <h2>{reports[kind].title}</h2>
          {isPayroll(kind) ? (
            <PayrollReport kind={kind} scope={scope} employeeField={invalidate => organizationFilter
              ? <DirectoryEmployee department={department} team={team} invalidate={invalidate} /> : <EmployeeId />} />
          ) : (
            <WorkFilters kind={kind} employeeField={invalidate => organizationFilter
              ? <DirectoryEmployee department={department} team={team} invalidate={invalidate} /> : <EmployeeId />} />
          )}
        </section>
      )}
    </>
  );
}

type EmployeeField = (invalidate: () => void) => ReactNode;

function EmployeeId() {
  return <label>ID nhân viên
    <input name="employee" required type="number" min="1" max={Number.MAX_SAFE_INTEGER} step="1" />
  </label>;
}

function DirectoryEmployee({ department, team, invalidate }: {
  department: string; team: string; invalidate: () => void;
}) {
  const [page, turn] = useState(0);
  const params = new URLSearchParams({ page: String(page) });
  if (department) params.set("departmentId", department);
  if (team) params.set("teamId", team);
  const { data, state } = useData<EmployeeDirectory>("/api/employees?" + params);
  return (
    <div className="report-employee">
      <label htmlFor="report-employee">Nhân viên
        <select id="report-employee" aria-label="Nhân viên" name="employee" required key={page} defaultValue="">
          <option value="">{state ? "Chọn sau khi danh bạ tải xong" : data?.items.length ? "Chọn nhân viên" : "Không có nhân viên phù hợp"}</option>
          {data?.items.map(person => <option key={person.id} value={person.id}>{person.employeeCode} · {person.fullName}</option>)}
        </select>
      </label>
      {state}
      {data && (page > 0 || (page + 1) * data.size < data.total) && (
        <Pagination label="Phân trang danh bạ"
          onPrevious={page ? () => { invalidate(); turn(page - 1); } : undefined}
          onNext={(page + 1) * data.size < data.total ? () => { invalidate(); turn(page + 1); } : undefined}>
          Trang {page + 1}
        </Pagination>
      )}
    </div>
  );
}

function WorkFilters({ kind, employeeField }: { kind: WorkKind; employeeField: EmployeeField }) {
  const [query, setQuery] = useState<{ employee: number; from: string; to: string; revision: number }>();
  const [error, fail] = useState("");
  const revision = useRef(0);
  function invalidate() { setQuery(undefined); fail(""); }
  return (
    <>
      <form className="report-filters report-query" onChange={invalidate} onSubmit={event => {
        event.preventDefault();
        const form = new FormData(event.currentTarget);
        const employee = positiveId(String(form.get("employee") ?? ""));
        const from = String(form.get("from") ?? "");
        const to = String(form.get("to") ?? "");
        invalidate();
        if (employee == null) { fail("Chọn nhân viên hoặc nhập ID nhân viên hợp lệ."); return; }
        if (!workRange(kind, from, to)) { fail("Chọn khoảng từ 1 đến 31 ngày làm việc hợp lệ."); return; }
        setQuery({ employee, from, to, revision: ++revision.current });
      }}>
        {employeeField(invalidate)}
        <label htmlFor="report-from">Từ ngày làm việc<DateTimeField id="report-from" name="from" required /></label>
        <label htmlFor="report-to">Đến hết ngày làm việc<DateTimeField id="report-to" name="to" required /></label>
        <button className="button button-primary">Xem báo cáo</button>
      </form>
      {error && <Alert>{error}</Alert>}
      {query ? <Work kind={kind} {...query} /> : (
        <ReportContext period="Chưa chọn" scope="Theo nhân viên" source={reports[kind].source} status="Chưa tra cứu" />
      )}
    </>
  );
}
