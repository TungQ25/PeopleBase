import { formatNumber, formatDate, titleCase } from "../utils/format";
import { vi } from "../locale/vi.ts";
import { useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { organizationApi, positionApi } from "../api/peoplebase";
import { errorMessage } from "../api/client";
import { Alert, EmptyState, LoadingState, PageHeader, StatusBadge } from "../components/Common";
import { useAuth } from "../context/AuthContext";
import {TeamFormDialog,DeactivationDialog} from "./OrganizationDialogs";
import type { OrganizationDepartmentDetail, OrganizationTeamDetail, OrganizationTeam, OrganizationManager, OrganizationEmployee, Position } from "../types";

export function ManagerLabel({ manager }: { manager?: OrganizationManager }) {
  return <span>{manager?.state === "ASSIGNED" ? manager.name : manager?.state === "UNASSIGNED" ? vi.people.unassigned : vi.people.notAvailable}</span>;
}

export function OrganizationPagination({ page, total, onPage }: { page: number; total: number; onPage: (page: number) => void }) {
  return <div className="org-pagination" aria-label="Phân trang"><span>Hiển thị {formatNumber(total ? page * 10 + 1 : 0)}–{formatNumber(Math.min((page + 1) * 10, total))} trên {formatNumber(total)}</span>
    <button className="button button-secondary" disabled={page === 0} onClick={() => onPage(page - 1)}>{vi.common.previous}</button>
    <span aria-current="page">{page + 1}</span><button className="button button-secondary" disabled={(page + 1) * 10 >= total} onClick={() => onPage(page + 1)}>{vi.common.next}</button></div>;
}

function EmployeePreview({ employees, departmentId, teamId }: { employees: OrganizationEmployee[]; departmentId: string; teamId?: string }) {
  const query = new URLSearchParams({ departmentId });
  if (teamId) query.set("teamId", teamId);
  return <section className="panel org-section"><h2>Danh sách nhân viên rút gọn</h2><Link className="button button-secondary" to={"/employees?" + query.toString()}>Xem tất cả nhân viên</Link><p className="muted">Chỉ hiển thị hồ sơ có phân công hiện tại mà bạn được xem. Đối tượng được bảo vệ cần quyền riêng.</p>
    {employees.length === 0 ? <EmptyState title="Không có nhân viên để hiển thị" description="Không có hồ sơ hiện tại trong phạm vi bạn được xem." /> : <div className="table-wrap"><table>
      <thead><tr><th>{vi.people.employees}</th><th>{vi.people.positions}</th><th>{vi.people.managementLevel}</th><th>{vi.common.status}</th><th>{vi.common.action}</th></tr></thead>
      <tbody>{employees.slice(0, 10).map(employee => <tr key={employee.id}><td><strong>{employee.name}</strong><div className="muted">{employee.code}</div></td>
        <td>{employee.position}</td><td>{titleCase(employee.managementLevel)}</td><td><StatusBadge value={employee.status} /></td>
        <td><Link to={"/employees/" + employee.id}>{vi.common.view}</Link></td></tr>)}</tbody></table></div>}
  </section>;
}

export function OrganizationDetailPage({ kind }: { kind: "department" | "position" }) {
  const { id, teamId } = useParams();
  const { can } = useAuth();
  const [department, setDepartment] = useState<OrganizationDepartmentDetail | null>(null);
  const [team, setTeam] = useState<OrganizationTeamDetail | null>(null);
  const [position, setPosition] = useState<Position | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [retry, setRetry] = useState(0);
  const [search, setSearch] = useState("");
  const [status, setStatus] = useState("all");
  const [managerFilter, setManagerFilter] = useState("all");
  const [page, setPage] = useState(0);
  const [teamForm,setTeamForm]=useState<OrganizationTeam|"new"|null>(null);
  const [deactivationPath,setDeactivationPath]=useState<string|null>(null);
  useEffect(() => {
    let current = true;
    async function load() {
      setLoading(true); setError("");
      try {
        if (!id || !/^\d+$/.test(id) || teamId && !/^\d+$/.test(teamId)) throw new Error("Thông tin tổ chức không hợp lệ.");
        if (kind === "position") {
          const result = await positionApi.get(Number(id)); if (current) setPosition(result);
        } else {
          const [result, selected] = await Promise.all([organizationApi.department(Number(id)), teamId ? organizationApi.team(Number(id), Number(teamId)) : Promise.resolve(null)]);
          if (current) {setDepartment(result); setTeam(selected);}
        }
      } catch (failure) {if (current) setError(errorMessage(failure));}
      finally {if (current) setLoading(false);}
    }
    void load();
    return () => {current = false;};
  }, [id, teamId, kind, retry]);
  if (loading) return <LoadingState />;
  const unit = kind === "department" ? "phòng ban" : "chức danh";
  if (error) return <div className="page"><Alert>{error}</Alert><button className="button button-secondary" onClick={() => setRetry(value => value + 1)}>{vi.common.retry}</button><Link to={"/" + kind + "s"}>{vi.common.back} {unit}</Link></div>;
  const item = team?.team ?? (kind === "position" ? position : department?.department);
  if (!item) return null;
  const canUpdate = teamId ? team?.team.canUpdate&&can("team.update") : (kind === "department" ? department?.department.canUpdate && can("department.update") : can("position.update", ["ORGANIZATION"]));
  const path=teamId?"/departments/"+id+"/teams/"+teamId:"/"+kind+"s/"+id;
  const teams = (department?.teams ?? []).filter(entry => (entry.code + " " + entry.name).toLowerCase().includes(search.trim().toLowerCase()) &&
    (status === "all" || String(entry.active) === status) && (managerFilter === "all" || entry.manager.state === managerFilter));
  const visiblePage = Math.min(page, Math.max(0, Math.ceil(teams.length / 10) - 1));
  const manager = team?.team.manager ?? department?.manager;
  const count = team ? team.team.employeeCount : department?.employeeCount;
  return <div className="page">
    <nav aria-label="Đường dẫn điều hướng" className="org-breadcrumb"><Link to={"/" + kind + "s"}>{kind === "department" ? vi.people.departments : vi.people.positions}</Link> / {teamId && <><Link to={"/departments/" + id}>{department?.department.name}</Link> / </>}{item.name}</nav>
    <PageHeader eyebrow={vi.people.organization} title={item.name} description={item.code} action={<><Link className="button button-secondary" to={teamId ? "/departments/" + id : "/" + kind + "s"}>{vi.common.back} {unit}</Link>
      {canUpdate && (teamId?<button className="button button-primary" onClick={()=>team&&setTeamForm(team.team)}>{vi.people.editTeam}</button>:<Link className="button button-primary" to={"/" + kind + "s?edit=" + item.id}>{vi.common.edit} {unit}</Link>)}
      {!teamId&&department?.canCreateTeam&&can("team.create")&&<button className="button button-primary" onClick={()=>setTeamForm("new")}>{vi.people.addTeam}</button>}</>} />
    {kind === "department" && <><Alert type="info">Bạn chỉ có thể xem thông tin bổ nhiệm quản lý tại đây. Thành viên nhóm không tự động được cấp quyền.</Alert>
      <div className="org-summary"><div className="panel">Hồ sơ nhân viên hiện có thể xem<strong>{count ?? "—"}</strong></div>
        {!teamId && <div className="panel">{vi.people.teams}<strong>{department?.teams.length}</strong></div>}
        <div className="panel">{teamId ? vi.access.teamManager : vi.access.departmentManager}<strong><ManagerLabel manager={manager} /></strong></div>
        <div className="panel">{vi.common.status}<strong><StatusBadge value={item.active ? "ACTIVE" : "INACTIVE"} /></strong></div></div></>}
    <section className="panel org-section"><h2>Thông tin {teamId ? "nhóm" : unit}</h2>
      <dl className="org-information"><div><dt>Mã</dt><dd>{item.code}</dd></div><div><dt>Tên</dt><dd>{item.name}</dd></div>
        <div><dt>{vi.common.description}</dt><dd>{item.description || "—"}</dd></div>
        {kind === "position" && <><div><dt>Trách nhiệm</dt><dd>{position?.responsibilities || "—"}</dd></div><div><dt>{vi.common.status}</dt><dd><StatusBadge value={item.active ? "ACTIVE" : "INACTIVE"} /></dd></div></>}
        {teamId && <div><dt>{vi.people.departments}</dt><dd><Link to={"/departments/" + id}>{department?.department.name}</Link></dd></div>}
      </dl>
      {canUpdate && item.active && <button className="button button-secondary" onClick={()=>setDeactivationPath(path)}>{vi.common.deactivate} {teamId ? "nhóm" : unit}</button>}
    </section>
    {kind === "position" && <Alert type="info">Thay đổi chức danh không ảnh hưởng đến phân công, cấp quản lý, vai trò hoặc lương. Số nhân viên sẽ hiển thị khi cách tính được phê duyệt.</Alert>}
    {department && !teamId && <section className="panel org-section"><h2>{vi.people.teams}</h2>
      <div className="list-toolbar"><div className="search-box"><input aria-label="Tìm kiếm nhóm" placeholder="Tìm theo tên hoặc mã nhóm" value={search} onChange={event => {setSearch(event.target.value); setPage(0);}} /></div>
        <select aria-label="Trạng thái nhóm" value={status} onChange={event => {setStatus(event.target.value); setPage(0);}}><option value="all">{vi.common.allStatuses}</option><option value="true">{vi.common.active}</option><option value="false">{vi.common.inactive}</option></select>
        <select aria-label={vi.access.teamManager} value={managerFilter} onChange={event => {setManagerFilter(event.target.value); setPage(0);}}><option value="all">{vi.people.allManagers}</option><option value="ASSIGNED">{vi.people.assigned}</option><option value="UNASSIGNED">{vi.people.unassigned}</option><option value="NOT_AUTHORIZED">{vi.people.notAvailable}</option></select>
        <button className="button button-secondary" onClick={() => {setSearch(""); setStatus("all"); setManagerFilter("all"); setPage(0);}}>{vi.common.clearFilters}</button></div>
      {teams.length === 0 ? <EmptyState title="Không tìm thấy nhóm" description="Không có nhóm phù hợp trong phòng ban này." /> : <><div className="table-wrap"><table>
        <thead><tr><th>{vi.people.teams}</th><th>{vi.access.teamManager}</th><th>{vi.people.employees}</th><th>{vi.common.status}</th><th>{vi.common.action}</th></tr></thead>
        <tbody>{teams.slice(visiblePage * 10, visiblePage * 10 + 10).map(entry => <tr key={entry.id}><td><strong>{entry.name}</strong><div className="muted">{entry.code}</div></td><td><ManagerLabel manager={entry.manager} /></td><td>{entry.employeeCount ?? "—"}</td>
          <td><StatusBadge value={entry.active ? "ACTIVE" : "INACTIVE"} /></td><td><div className="row-actions"><Link to={"/departments/" + id + "/teams/" + entry.id}>{vi.common.view}</Link>{entry.canUpdate&&can("team.update")&&<><button className="button button-ghost button-small" onClick={()=>setTeamForm(entry)}>{vi.people.editTeam}</button>{entry.active&&<button className="button button-secondary button-small" onClick={()=>setDeactivationPath("/departments/"+id+"/teams/"+entry.id)}>{vi.people.deactivateTeam}</button>}</>}</div></td></tr>)}</tbody></table></div><OrganizationPagination page={visiblePage} total={teams.length} onPage={setPage} /></>}
    </section>}
    {kind === "department" && id && can("employee.view") && <EmployeePreview employees={team?.employees ?? department?.employees ?? []} departmentId={id} teamId={teamId} />}
    {department && <p className="muted">Phân công tính đến ngày {formatDate(department.asOf)}. Vị trí quản lý còn trống sẽ không được tự động thay thế.</p>}
    {teamForm&&department&&<TeamFormDialog department={department.department} team={teamForm==="new"?undefined:teamForm} onClose={()=>setTeamForm(null)} onSuccess={()=>{setTeamForm(null);setRetry(value=>value+1);}}/>}
    {deactivationPath&&<DeactivationDialog path={deactivationPath} onClose={()=>setDeactivationPath(null)} onSuccess={()=>{setDeactivationPath(null);setRetry(value=>value+1);}}/>}
  </div>;
}
