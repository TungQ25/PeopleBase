import { useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { organizationApi, positionApi } from "../api/peoplebase";
import { errorMessage } from "../api/client";
import { Alert, EmptyState, LoadingState, PageHeader, StatusBadge } from "../components/Common";
import { useAuth } from "../context/AuthContext";
import {TeamFormDialog,DeactivationDialog} from "./OrganizationDialogs";
import type { OrganizationDepartmentDetail, OrganizationTeamDetail, OrganizationTeam, OrganizationManager, OrganizationEmployee, Position } from "../types";

export function ManagerLabel({ manager }: { manager?: OrganizationManager }) {
  return <span>{manager?.state === "ASSIGNED" ? manager.name : manager?.state === "UNASSIGNED" ? "Unassigned" : "Not available"}</span>;
}

export function OrganizationPagination({ page, total, onPage }: { page: number; total: number; onPage: (page: number) => void }) {
  return <div className="org-pagination" aria-label="Pagination"><span>Showing {total ? page * 10 + 1 : 0}–{Math.min((page + 1) * 10, total)} of {total}</span>
    <button className="button button-secondary" disabled={page === 0} onClick={() => onPage(page - 1)}>Previous</button>
    <span aria-current="page">{page + 1}</span><button className="button button-secondary" disabled={(page + 1) * 10 >= total} onClick={() => onPage(page + 1)}>Next</button></div>;
}

function EmployeePreview({ employees, departmentId, teamId }: { employees: OrganizationEmployee[]; departmentId: string; teamId?: string }) {
  const query = new URLSearchParams({ departmentId });
  if (teamId) query.set("teamId", teamId);
  return <section className="panel org-section"><h2>Employee Preview</h2><Link className="button button-secondary" to={"/employees?" + query.toString()}>View All Employees</Link><p className="muted">Visible records with a current assignment. Protected targets require separate authority.</p>
    {employees.length === 0 ? <EmptyState title="No visible employees" description="No current records are available within your employee access." /> : <div className="table-wrap"><table>
      <thead><tr><th>Employee</th><th>Position</th><th>Management Level</th><th>Status</th><th>Actions</th></tr></thead>
      <tbody>{employees.slice(0, 10).map(employee => <tr key={employee.id}><td><strong>{employee.name}</strong><div className="muted">{employee.code}</div></td>
        <td>{employee.position}</td><td>{employee.managementLevel.replaceAll("_", " ")}</td><td><StatusBadge value={employee.status} /></td>
        <td><Link to={"/employees/" + employee.id}>View</Link></td></tr>)}</tbody></table></div>}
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
        if (!id || !/^\d+$/.test(id) || teamId && !/^\d+$/.test(teamId)) throw new Error("Invalid organization record.");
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
  if (error) return <div className="page"><Alert>{error}</Alert><button className="button button-secondary" onClick={() => setRetry(value => value + 1)}>Retry</button><Link to={"/" + kind + "s"}>Back to {kind}s</Link></div>;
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
    <nav aria-label="Breadcrumb" className="org-breadcrumb"><Link to={"/" + kind + "s"}>{kind === "department" ? "Departments" : "Positions"}</Link> / {teamId && <><Link to={"/departments/" + id}>{department?.department.name}</Link> / </>}{item.name}</nav>
    <PageHeader eyebrow="Organization" title={item.name} description={item.code} action={<><Link className="button button-secondary" to={teamId ? "/departments/" + id : "/" + kind + "s"}>Back to {teamId ? "Department" : kind + "s"}</Link>
      {canUpdate && (teamId?<button className="button button-primary" onClick={()=>team&&setTeamForm(team.team)}>Edit Team</button>:<Link className="button button-primary" to={"/" + kind + "s?edit=" + item.id}>Edit {kind}</Link>)}
      {!teamId&&department?.canCreateTeam&&can("team.create")&&<button className="button button-primary" onClick={()=>setTeamForm("new")}>Add Team</button>}</>} />
    {kind === "department" && <><Alert type="info">Manager assignments are read-only here. Membership does not grant permissions.</Alert>
      <div className="org-summary"><div className="panel">Visible current employee records<strong>{count ?? "—"}</strong></div>
        {!teamId && <div className="panel">Teams<strong>{department?.teams.length}</strong></div>}
        <div className="panel">{teamId ? "Team" : "Department"} Manager<strong><ManagerLabel manager={manager} /></strong></div>
        <div className="panel">Status<strong><StatusBadge value={item.active ? "ACTIVE" : "INACTIVE"} /></strong></div></div></>}
    <section className="panel org-section"><h2>{teamId ? "Team" : kind === "department" ? "Department" : "Position"} Information</h2>
      <dl className="org-information"><div><dt>Code</dt><dd>{item.code}</dd></div><div><dt>Name</dt><dd>{item.name}</dd></div>
        <div><dt>Description</dt><dd>{item.description || "—"}</dd></div>
        {kind === "position" && <><div><dt>Responsibilities</dt><dd>{position?.responsibilities || "—"}</dd></div><div><dt>Status</dt><dd><StatusBadge value={item.active ? "ACTIVE" : "INACTIVE"} /></dd></div></>}
        {teamId && <div><dt>Department</dt><dd><Link to={"/departments/" + id}>{department?.department.name}</Link></dd></div>}
      </dl>
      {canUpdate && item.active && <button className="button button-secondary" onClick={()=>setDeactivationPath(path)}>Deactivate {teamId?"Team":kind}</button>}
    </section>
    {kind === "position" && <Alert type="info">Position changes do not change assignments, Management Levels, Roles or compensation. Employee counts remain unavailable until their metric contract is approved.</Alert>}
    {department && !teamId && <section className="panel org-section"><h2>Teams</h2>
      <div className="list-toolbar"><div className="search-box"><input aria-label="Search teams" placeholder="Search team name or code" value={search} onChange={event => {setSearch(event.target.value); setPage(0);}} /></div>
        <select aria-label="Team status" value={status} onChange={event => {setStatus(event.target.value); setPage(0);}}><option value="all">All statuses</option><option value="true">Active</option><option value="false">Inactive</option></select>
        <select aria-label="Team manager" value={managerFilter} onChange={event => {setManagerFilter(event.target.value); setPage(0);}}><option value="all">All managers</option><option value="ASSIGNED">Assigned</option><option value="UNASSIGNED">Unassigned</option><option value="NOT_AUTHORIZED">Not available</option></select>
        <button className="button button-secondary" onClick={() => {setSearch(""); setStatus("all"); setManagerFilter("all"); setPage(0);}}>Clear Filters</button></div>
      {teams.length === 0 ? <EmptyState title="No teams found" description="No matching teams are available in this department." /> : <><div className="table-wrap"><table>
        <thead><tr><th>Team</th><th>Team Manager</th><th>Employees</th><th>Status</th><th>Actions</th></tr></thead>
        <tbody>{teams.slice(visiblePage * 10, visiblePage * 10 + 10).map(entry => <tr key={entry.id}><td><strong>{entry.name}</strong><div className="muted">{entry.code}</div></td><td><ManagerLabel manager={entry.manager} /></td><td>{entry.employeeCount ?? "—"}</td>
          <td><StatusBadge value={entry.active ? "ACTIVE" : "INACTIVE"} /></td><td><div className="row-actions"><Link to={"/departments/" + id + "/teams/" + entry.id}>View</Link>{entry.canUpdate&&can("team.update")&&<><button className="button button-ghost button-small" onClick={()=>setTeamForm(entry)}>Edit Team</button>{entry.active&&<button className="button button-secondary button-small" onClick={()=>setDeactivationPath("/departments/"+id+"/teams/"+entry.id)}>Deactivate Team</button>}</>}</div></td></tr>)}</tbody></table></div><OrganizationPagination page={visiblePage} total={teams.length} onPage={setPage} /></>}
    </section>}
    {kind === "department" && id && can("employee.view") && <EmployeePreview employees={team?.employees ?? department?.employees ?? []} departmentId={id} teamId={teamId} />}
    {department && <p className="muted">Assignments as of {department.asOf}. No manager is substituted for a vacant unit.</p>}
    {teamForm&&department&&<TeamFormDialog department={department.department} team={teamForm==="new"?undefined:teamForm} onClose={()=>setTeamForm(null)} onSuccess={()=>{setTeamForm(null);setRetry(value=>value+1);}}/>}
    {deactivationPath&&<DeactivationDialog path={deactivationPath} onClose={()=>setDeactivationPath(null)} onSuccess={()=>{setDeactivationPath(null);setRetry(value=>value+1);}}/>}
  </div>;
}
