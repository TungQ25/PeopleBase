import { useEffect, useState } from "react";
import { Link, NavLink, useLocation, useNavigate, useParams } from "react-router-dom";
import { managementLevelsApi as api } from "../api/managementLevels";
import type { LevelAudit, LevelChange, LevelDirectory, LevelMember, LevelPage, LevelPolicy, PermissionOption } from "../api/managementLevels";
import { ApiRequestError, errorMessage } from "../api/client";
import { AccountDialog } from "../components/AccountDialog";
import { Alert, EmptyState, LoadingState, PageHeader } from "../components/Common";
import { useAuth } from "../context/AuthContext";
import type { DataScope } from "../types";
import "./ManagementLevelsPage.css";

const base = "/management-levels";
const labels = { EMPLOYEE: "Employee", TEAM_MANAGER: "Team Manager", DEPARTMENT_MANAGER: "Department Manager", CEO: "CEO" };
function Scope({value, mandatory = false}: {value?: string | null; mandatory?: boolean}) { return <span className={`level-scope ${mandatory ? "level-mandatory" : ""}`}>{value ?? "Not granted"}{mandatory && <span title="Mandatory permission"> · Locked</span>}</span>; }
function Pager({page, total, size, onPage}: {page: number; total: number; size: number; onPage: (page: number) => void}) { return <div className="level-pager"><span>{total} results · Page {page + 1} of {Math.max(1, Math.ceil(total / size))}</span><div className="row-actions"><button className="button button-secondary" disabled={page === 0} onClick={() => onPage(page-1)}>Previous</button><button className="button button-secondary" disabled={(page+1)*size >= total} onClick={() => onPage(page+1)}>Next</button></div></div>; }

export function ManagementLevelsPage() {
  const {level: code} = useParams();
  const location = useLocation();
  const {account} = useAuth();
  const [data, setData] = useState<LevelDirectory>();
  const [error, setError] = useState("");
  const [reload, setReload] = useState(0);
  const [loadedFor, setLoadedFor] = useState("");
  // A refreshed grant set must also refresh server-derived editability and member visibility.
  const grantKey = JSON.stringify(account?.grants);
  const requestKey = `${location.pathname}:${reload}:${grantKey}`;
  useEffect(() => {
    let active = true;
    api.directory().then(result => { if (active) {setData(result);setError("");setLoadedFor(requestKey);} })
      .catch(failure => { if (active) {setError(errorMessage(failure));setData(undefined);setLoadedFor(requestKey);} });
    return () => {active = false;};
  }, [requestKey]);
  const level = data?.levels.find(entry => entry.code === code);
  const section = location.pathname === `${base}/matrix` ? "matrix" : location.pathname === `${base}/audit` ? "audit" : "overview";
  const edit = location.pathname.endsWith("/edit");
  const loading = loadedFor !== requestKey;
  return <div className="page management-levels">
    <PageHeader eyebrow="Account & Access Management" title="Management Levels" description="Baseline permissions and data scopes for the four fixed management levels." />
    <nav className="level-tabs" aria-label="Management Level views"><NavLink to={base} end className={section === "overview" ? "active" : ""}>Management Levels</NavLink><NavLink to={`${base}/matrix`}>Permission Matrix</NavLink><NavLink to={`${base}/audit`}>Change Audit</NavLink></nav>
    {error && <Alert>{error} <button className="text-button" onClick={() => setReload(n => n+1)}>Reload</button></Alert>}
    {loading ? <LoadingState /> : data && <>
      {code ? level ? edit ? <LevelEditor key={`${code}:${level.revision}:${grantKey}`} level={level} permissions={data.permissions} onReload={() => setReload(n => n+1)} /> : <LevelDetail key={`${code}:${grantKey}`} level={level} permissions={data.permissions} saved={!!(location.state as {saved?: boolean} | null)?.saved} /> : <Alert>Management Level not found. <Link to={base}>Return to directory</Link></Alert>
        : section === "matrix" ? <Matrix data={data} /> : section === "audit" ? <Audit levels={data.levels} /> : <Overview data={data} />}
    </>}
  </div>;
}

function Overview({data}: {data: LevelDirectory}) {
  return <><Alert type="info">Levels are fixed. Each permission has its own scope; levels do not inherit permissions. CEO access follows configured grants.</Alert>
    <div className="level-cards">{data.levels.map((level,i) => <section className="panel level-card" key={level.code}><span className="level-number">LEVEL {i}</span><h2>{labels[level.code]}</h2><p>{level.allowedScopes.join(" / ")}</p></section>)}</div>
    <section className="panel"><div className="panel-heading"><h2>Level Directory</h2><span>4 fixed levels</span></div><div className="table-wrap"><table className="employee-table"><thead><tr><th>Level</th><th>Code</th><th>Allowed scopes</th><th>Visible assigned employees</th><th>Actions</th></tr></thead><tbody>{data.levels.map(level => <tr key={level.code}><td>{labels[level.code]}</td><td><code>{level.code}</code></td><td>{level.allowedScopes.join(" / ")}</td><td>{level.visibleEmployeeCount ?? "Restricted"}</td><td><Link to={`${base}/${level.code}`}>View</Link></td></tr>)}</tbody></table></div></section>
  </>;
}
function LevelDetail({level, permissions, saved}: {level: LevelPolicy; permissions: PermissionOption[]; saved: boolean}) {
  return <>
    <Link className="text-button" to={base}>← All Management Levels</Link>
    {saved && <Alert type="success">Management Level configuration saved.</Alert>}
    <section className="panel form-section"><div className="panel-heading"><h2>{labels[level.code]} · Level Info</h2><div className="row-actions"><Link className="button button-secondary" to={`${base}/matrix`}>View matrix</Link>{level.canConfigure && <Link className="button button-primary" to={`${base}/${level.code}/edit`}>Configure permissions</Link>}</div></div><dl className="level-info"><div><dt>Code</dt><dd>{level.code}</dd></div><div><dt>Allowed scopes</dt><dd>{level.allowedScopes.join(" / ")}</dd></div><div><dt>Visible employees</dt><dd>{level.visibleEmployeeCount ?? "Restricted"}</dd></div></dl><p className="muted">Configuration changes baseline grants, never employee assignments or supplemental Roles.</p></section>
    <section className="panel"><div className="panel-heading"><h2>Baseline Permissions</h2><span>{level.permissions.length} configured</span></div><div className="table-wrap"><table className="employee-table"><thead><tr><th>Permission</th><th>Module</th><th>Scope</th><th>Last updated</th></tr></thead><tbody>{level.permissions.map(link => {const p=permissions.find(p => p.code === link.permission);return <tr key={link.permission}><td>{p?.name ?? link.permission}<small className="table-secondary">{link.permission}{p?.active === false ? " · Inactive" : ""}</small></td><td>{p?.module ?? "—"}</td><td><Scope value={link.scope} mandatory={link.mandatory} /></td><td>{link.updatedAt ? link.updatedAt.replace("T", " ") : "—"}<small className="table-secondary">{link.updatedBy}</small></td></tr>;})}</tbody></table></div>{!level.permissions.length && <EmptyState title="No baseline permissions" description="No permissions are configured for this level." />}</section>
    <Members level={level} />
    <Alert type="info">Employee and account visibility follows your effective grants, scopes and protected target rules. This page does not change employee Management Levels.</Alert>
  </>;
}
function Members({level}: {level: LevelPolicy}) {
  const [page,setPage]=useState(0), [result,setResult]=useState<LevelPage<LevelMember>>(), [error,setError]=useState("");
  const [loadedPage,setLoadedPage]=useState(-1);
  useEffect(() => {let active=true;if(level.canViewEmployees) api.members(level.code,page).then(r => {if(active){setResult(r);setError("");setLoadedPage(page);}}).catch(e => {if(active){setError(errorMessage(e));setResult(undefined);setLoadedPage(page);}});return () => {active=false;};},[level.code,level.canViewEmployees,page]);
  return <section className="panel"><div className="panel-heading"><h2>Assigned Employees</h2><span>Read only · current assignments</span></div>{!level.canViewEmployees ? <p className="level-padding">Employee visibility is restricted by your permissions.</p> : <>{error && <Alert>{error}</Alert>}{loadedPage !== page ? <LoadingState /> : result && <><div className="table-wrap"><table className="employee-table"><thead><tr><th>Employee</th><th>Position</th><th>Department / Team</th><th>Account status</th></tr></thead><tbody>{result.items.map(m => <tr key={m.employeeId}><td><Link to={`/employees/${m.employeeId}`}>{m.fullName}</Link><small className="table-secondary">{m.employeeCode}</small></td><td>{m.position}</td><td>{m.department ?? "—"}<small className="table-secondary">{m.team}</small></td><td>{m.canViewAccount ? m.accountStatus ?? "No account" : "Restricted"}</td></tr>)}</tbody></table></div>{!result.items.length && <EmptyState title="No visible employees" description="No current assignments are visible within your authorized scope." />}<Pager {...result} onPage={setPage} /></>}</>}</section>;
}
function PermissionFilters({permissions, search, module, setSearch, setModule}: {permissions: PermissionOption[];search: string;module: string;setSearch: (s:string)=>void;setModule:(s:string)=>void}) {
  return <div className="level-filters"><label><span>Search permission</span><input type="search" value={search} onChange={e => setSearch(e.target.value)} placeholder="Search code or name" /></label><label><span>Module</span><select value={module} onChange={e => setModule(e.target.value)}><option value="">All modules</option>{[...new Set(permissions.map(p=>p.module))].sort().map(m=><option key={m}>{m}</option>)}</select></label></div>;
}
function filtered(permissions: PermissionOption[],search:string,module:string) {return permissions.filter(p=>(!module||p.module===module)&&`${p.code} ${p.name}`.toLowerCase().includes(search.toLowerCase().trim()));}
function Matrix({data}: {data: LevelDirectory}) {
  const [search,setSearch]=useState(""), [module,setModule]=useState("");const visible=filtered(data.permissions,search,module);
  return <section className="panel"><div className="panel-heading"><h2>Permission Matrix</h2><span>Mandatory permissions are locked</span></div><PermissionFilters permissions={data.permissions} {...{search,module,setSearch,setModule}} /><div className="table-wrap"><table className="employee-table level-matrix"><thead><tr><th>Permission</th>{data.levels.map(l=><th key={l.code}><Link to={`${base}/${l.code}`}>{labels[l.code]}</Link></th>)}</tr></thead><tbody>{visible.map(p=><tr key={p.code}><td>{p.name}<small className="table-secondary">{p.code} · {p.module}{!p.active ? " · Inactive" : ""}</small></td>{data.levels.map(l=>{const link=l.permissions.find(m=>m.permission===p.code);return <td key={l.code}><Scope value={link?.scope} mandatory={link?.mandatory} /></td>;})}</tr>)}</tbody></table></div>{!visible.length && <EmptyState title="No matching permissions" description="Try a different search or module." />}<div className="level-padding"><h3>Data Scope Reference</h3><p>SELF — Own records · TEAM — Managed team · DEPARTMENT — Managed department · ORGANIZATION — Organization</p><p className="muted">Scopes are checked per grant. Mandatory SELF is retained. No automatic inheritance between levels.</p></div></section>;
}
function LevelEditor({level,permissions,onReload}: {level: LevelPolicy;permissions:PermissionOption[];onReload:()=>void}) {
  const navigate=useNavigate(), {refreshAccount}=useAuth();
  const [draft,setDraft]=useState<Record<string,DataScope|null>>(()=>Object.fromEntries(level.permissions.map(p=>[p.permission,p.scope])));
  const [search,setSearch]=useState(""),[module,setModule]=useState(""),[confirm,setConfirm]=useState(false),[reason,setReason]=useState(""),[busy,setBusy]=useState(false),[error,setError]=useState(""),[stale,setStale]=useState(false);
  const changes: LevelChange[]=permissions.filter(p=>(draft[p.code]??null)!==(level.permissions.find(l=>l.permission===p.code)?.scope??null)).map(p=>({permission:p.code,scope:draft[p.code]??null}));
  async function save(){setBusy(true);setError("");try{await api.configure(level.code,level.revision,changes,reason.trim());await refreshAccount();navigate(`${base}/${level.code}`,{replace:true,state:{saved:true}});}catch(e){setError(errorMessage(e));if(e instanceof ApiRequestError && (e.status===409||e.status===403)){setStale(true);await refreshAccount().catch(()=>{});}}finally{setBusy(false);}}
  if(!level.canConfigure) return <Alert>You do not have authority to configure this Management Level. <Link to={`${base}/${level.code}`}>View details</Link></Alert>;
  return <><Link className="text-button" to={`${base}/${level.code}`}>← {labels[level.code]}</Link><section className="panel"><div className="panel-heading"><h2>Configure {labels[level.code]} Permissions</h2><span>{changes.length} pending changes</span></div><div className="level-padding"><p>Choose permissions and a scope for each grant. Mandatory permissions stay locked at SELF.</p><p className="muted">Only permissions you are authorized to delegate can be changed. Review all changes before saving.</p></div><PermissionFilters {...{permissions,search,module,setSearch,setModule}} /><div className="table-wrap"><table className="employee-table"><thead><tr><th>Enabled</th><th>Permission</th><th>Module</th><th>Data scope</th><th>Policy</th></tr></thead><tbody>{filtered(permissions,search,module).map(p=>{const link=level.permissions.find(l=>l.permission===p.code),editable=p.active&&level.editablePermissions.includes(p.code)&&!busy&&!stale;return <tr key={p.code}><td><input type="checkbox" aria-label={`Enable ${p.code}`} checked={!!draft[p.code]} disabled={!editable} onChange={e=>setDraft({...draft,[p.code]:e.target.checked?level.allowedScopes[0]:null})} /></td><td>{p.name}<small className="table-secondary">{p.code}</small></td><td>{p.module}</td><td><select aria-label={`Scope for ${p.code}`} disabled={!editable||!draft[p.code]} value={draft[p.code]??""} onChange={e=>setDraft({...draft,[p.code]:e.target.value as DataScope})}><option value="">Not granted</option>{level.allowedScopes.map(s=><option key={s}>{s}</option>)}</select></td><td>{link?.mandatory ? "Mandatory · Locked" : !p.active ? "Inactive · Locked" : !editable ? "Read only" : "Configurable"}</td></tr>;})}</tbody></table></div>{!filtered(permissions,search,module).length && <EmptyState title="No matching permissions" description="Try a different search or module." />}<div className="level-editor-actions"><Link className="button button-secondary" to={`${base}/${level.code}`}>Cancel</Link><button className="button button-primary" disabled={!changes.length||stale} onClick={()=>setConfirm(true)}>Review changes ({changes.length})</button></div></section>
    {confirm && <AccountDialog title="Confirm Management Level Changes" busy={busy} onClose={()=>setConfirm(false)}><form className="modal-form level-confirm" onSubmit={e=>{e.preventDefault();void save();}}><p><strong>{labels[level.code]}</strong> · {level.code}</p><p>Review the permission and scope changes below.</p><div className="table-wrap"><table className="employee-table"><thead><tr><th>Permission</th><th>Before</th><th>After</th><th>Change</th></tr></thead><tbody>{changes.map(c=>{const before=level.permissions.find(l=>l.permission===c.permission)?.scope;return <tr key={c.permission}><td>{c.permission}</td><td><Scope value={before} /></td><td><Scope value={c.scope} /></td><td>{!before?"Grant":!c.scope?"Revoke":"Scope change"}</td></tr>;})}</tbody></table></div><Alert type="warning">Changes apply to effective baseline grants for this level. Supplemental Roles remain independent. {level.visibleEmployeeCount === null ? "Employee impact is restricted by your read permissions." : `${level.visibleEmployeeCount} assigned employees are visible within your authorized scope.`} Existing sessions follow the current session policy.</Alert><label><span>Reason for change *</span><textarea autoComplete="off" required maxLength={2000} value={reason} disabled={busy||stale} onChange={e=>setReason(e.target.value)} /></label>{error && <Alert>{error}</Alert>}{stale && <p>Permissions or configuration changed. <button type="button" className="text-button" onClick={onReload}>Reload configuration</button> and review again.</p>}<div className="row-actions"><button className="button button-secondary" data-cancel type="button" disabled={busy} onClick={()=>setConfirm(false)}>Cancel</button><button className="button button-primary" disabled={busy||stale||!reason.trim()}>{busy?"Saving…":"Confirm changes"}</button></div></form></AccountDialog>}
  </>;
}
function Audit({levels}: {levels:LevelPolicy[]}) {
  const [filters,setFilters]=useState({level:"",change:"",from:"",to:""}),[page,setPage]=useState(0),[result,setResult]=useState<LevelPage<LevelAudit>>(),[error,setError]=useState("");
  const key=JSON.stringify({...filters,page}),[loadedKey,setLoadedKey]=useState("");
  useEffect(()=>{let active=true;api.audit({...JSON.parse(key),size:20}).then(r=>{if(active){setResult(r);setError("");setLoadedKey(key);}}).catch(e=>{if(active){setError(errorMessage(e));setResult(undefined);setLoadedKey(key);}});return ()=>{active=false;};},[key]);
  function filter(field:keyof typeof filters,value:string){setFilters({...filters,[field]:value});setPage(0);}
  return <section className="panel"><div className="panel-heading"><h2>Change Audit</h2><span>Management Level permission changes</span></div><div className="level-filters"><label><span>Level</span><select value={filters.level} onChange={e=>filter("level",e.target.value)}><option value="">All levels</option>{levels.map(l=><option key={l.code} value={l.code}>{labels[l.code]}</option>)}</select></label><label><span>Change</span><select value={filters.change} onChange={e=>filter("change",e.target.value)}><option value="">All changes</option>{["GRANT","REVOKE","SCOPE_CHANGE","UNCHANGED"].map(c=><option key={c}>{c}</option>)}</select></label><label><span>From date (UTC)</span><input type="date" value={filters.from} onChange={e=>filter("from",e.target.value)} /></label><label><span>To date (UTC)</span><input type="date" value={filters.to} onChange={e=>filter("to",e.target.value)} /></label></div>{error&&<Alert>{error}</Alert>}{loadedKey!==key?<LoadingState/>:result&&<><div className="table-wrap"><table className="employee-table"><thead><tr><th>Time (UTC) / Actor</th><th>Level</th><th>Permission</th><th>Before → After</th><th>Change</th><th>Reason</th></tr></thead><tbody>{result.items.map(a=><tr key={a.id}><td>{a.occurredAt.replace("T"," ")}<small className="table-secondary">{a.actor}</small></td><td>{labels[a.level]}</td><td>{a.permission}</td><td>{a.beforeScope??"Not granted"} → {a.afterScope??"Not granted"}</td><td>{a.change}</td><td className="level-audit-reason">{a.reason}</td></tr>)}</tbody></table></div>{!result.items.length&&<EmptyState title="No configuration changes" description="No Management Level permission changes match these filters."/>}<Pager {...result} onPage={setPage}/></>}</section>;
}
