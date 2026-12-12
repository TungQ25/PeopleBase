import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import type { FormEvent } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { departmentApi, positionApi, organizationApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, EmptyState, LoadingState, Modal, PageHeader, StatusBadge } from "../components/Common";
import { Icon } from "../components/Icon";
import { useAuth } from "../context/AuthContext";
import { organizationScope } from "../routes/permissions";
import { ManagerLabel, OrganizationPagination } from "./OrganizationDetailPage";
import { DeactivationDialog } from "./OrganizationDialogs";
import type { Department, Position, OrganizationDepartmentEntry } from "../types";

type OrganizationItem = Department | Position;
type Kind = "department" | "position";
interface FormState { code: string; name: string; description: string; responsibilities: string }
const emptyForm: FormState = { code: "", name: "", description: "", responsibilities: "" };

export function OrganizationPage({ kind }: { kind: Kind }) {
  const { can } = useAuth();
  const [params, setParams] = useSearchParams();
  const editId = params.get("edit");
  const openedEditId = useRef<string | null>(null);
  const returnFocus = useRef<HTMLElement | null>(null);
  const organizationView = can("organization.view", ["TEAM", "DEPARTMENT", "ORGANIZATION"]);
  const [items, setItems] = useState<OrganizationItem[]>([]);
  const [directory, setDirectory] = useState<OrganizationDepartmentEntry[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [success, setSuccess] = useState("");
  const [search, setSearch] = useState("");
  const [statusFilter, setStatusFilter] = useState("all");
  const [managerFilter, setManagerFilter] = useState("all");
  const [page, setPage] = useState(0);
  const [editing, setEditing] = useState<OrganizationItem | "new" | null>(null);
  const [deactivating,setDeactivating] = useState<OrganizationItem|null>(null);
  const [form, setForm] = useState<FormState>(emptyForm);
  const [formError, setFormError] = useState("");
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [submitting, setSubmitting] = useState(false);
  const canCreate = can(kind + ".create", organizationScope);
  const canUpdatePosition = can("position.update", organizationScope);
  const label = kind === "department" ? "Department" : "Position";
  const api = kind === "department" ? departmentApi : positionApi;
  const canUpdate = (item: OrganizationItem) => "hrDepartment" in item ? item.canUpdate && can("department.update") : canUpdatePosition;

  const load = useCallback(async () => {
    try {
      setError("");
      if (kind === "department" && organizationView) {
        const entries = await organizationApi.departments();
        setDirectory(entries); setItems(entries.map(entry => entry.department));
      } else setItems(await api.list());
    } catch (requestError) { setError(errorMessage(requestError)); }
    finally { setLoading(false); }
  }, [api, kind, organizationView]);

  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect
    void load();
  }, [load]);

  const filtered = useMemo(() => items.filter(item => {
    const manager = directory.find(entry => entry.department.id === item.id)?.manager;
    return (statusFilter === "all" || String(item.active) === statusFilter) &&
      (item.code + " " + item.name + " " + (item.description || "")).toLowerCase().includes(search.trim().toLowerCase()) &&
      (managerFilter === "all" || manager?.state === managerFilter);
  }), [items, search, statusFilter, managerFilter, directory]);
  const visiblePage = Math.min(page, Math.max(0, Math.ceil(filtered.length / 10) - 1));

  const openForm = useCallback((item: OrganizationItem | "new") => {
    returnFocus.current = document.activeElement as HTMLElement | null;
    setEditing(item);
    setForm(item === "new" ? emptyForm : { code: item.code, name: item.name, description: item.description || "",
      responsibilities: "responsibilities" in item ? item.responsibilities ?? "" : "" });
    setFormError(""); setFieldErrors({});
  }, []);

  useEffect(() => {
    if (!editId) {openedEditId.current = null; return;}
    if (loading || openedEditId.current === editId) return;
    openedEditId.current = editId;
    const item = items.find(entry => String(entry.id) === editId);
    // Restore the approved edit dialog when navigating from a detail screen.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    if (item) openForm(item);
    setParams({}, { replace: true });
  }, [editId, loading, items, openForm, setParams]);

  useEffect(() => {
    if (!editing) return;
    return () => {if (returnFocus.current?.isConnected) returnFocus.current.focus();};
  }, [editing]);

  useEffect(() => {
    if (!editing) return;
    const handler = (event: KeyboardEvent) => {
      if (event.key === "Escape" && !submitting) setEditing(null);
      if (event.key !== "Tab") return;
      const controls = Array.from(document.querySelectorAll<HTMLElement>('[role="dialog"] button:not(:disabled), [role="dialog"] input, [role="dialog"] textarea')).filter(element => element.offsetParent !== null);
      const first = controls[0], last = controls[controls.length - 1];
      if (event.shiftKey && document.activeElement === first) {event.preventDefault(); last?.focus();}
      else if (!event.shiftKey && document.activeElement === last) {event.preventDefault(); first?.focus();}
    };
    document.addEventListener("keydown", handler);
    return () => {document.removeEventListener("keydown", handler);};
  }, [editing, submitting]);

  async function submit(event: FormEvent) {
    event.preventDefault(); setSubmitting(true); setFormError(""); setFieldErrors({});
    const payload = {code: form.code, name: form.name, description: form.description.trim() || null};
    try {
      if (kind === "department") {
        if (editing === "new") await departmentApi.create(payload);
        else if (editing) await departmentApi.update(editing.id, payload, editing.revision);
      } else {
        const value = {...payload, responsibilities: form.responsibilities.trim() || null};
        if (editing === "new") await positionApi.create(value);
        else if (editing) await positionApi.update(editing.id, value, editing.revision);
      }
      setSuccess(label + (editing === "new" ? " created." : " updated."));
      setEditing(null); await load();
    } catch (requestError) {
      setFormError(errorMessage(requestError));
      if (requestError instanceof ApiRequestError) setFieldErrors(requestError.fieldErrors);
    } finally {setSubmitting(false);}
  }
  const clear = () => {setSearch(""); setStatusFilter("all"); setManagerFilter("all"); setPage(0);};
  return (<div className="page">
    <PageHeader eyebrow="Organization" title={label + "s"} description={kind === "department" ? "Manage departments and organizational structure within your authorized scope." : "Manage job titles and professional responsibilities."}
      action={canCreate && <button className="button button-primary" onClick={() => openForm("new")}><Icon name="plus" />Add {label.toLowerCase()}</button>} />
    {error && <Alert>{error}</Alert>}
    {success && <Alert type="success" onClose={() => setSuccess("")}>{success}</Alert>}
    {kind === "position" && !loading && !error && <div className="org-summary">
      <div className="panel">Total Positions<strong>{items.length}</strong></div>
      <div className="panel">Active Positions<strong>{items.filter(item => item.active).length}</strong></div>
      <div className="panel">Inactive Positions<strong>{items.filter(item => !item.active).length}</strong></div>
    </div>}
    <Alert type="info">{kind === "department" ? "Manager and employee information requires separate access. Employee counts include visible records with a current assignment, not deactivation dependencies." : "Positions describe work. Management Levels, Roles and access rights are managed separately."}</Alert>
    <section className="panel list-panel">
      <div className="list-toolbar">
        <div className="search-box"><Icon name="search" /><input aria-label={"Search " + label.toLowerCase() + "s"} placeholder={"Search " + label.toLowerCase() + " name or code"} value={search} onChange={event => {setSearch(event.target.value); setPage(0);}} /></div>
        <select aria-label="Status" value={statusFilter} onChange={event => {setStatusFilter(event.target.value); setPage(0);}}><option value="all">All statuses</option><option value="true">Active</option><option value="false">Inactive</option></select>
        {kind === "department" && organizationView && <select aria-label="Manager" value={managerFilter} onChange={event => {setManagerFilter(event.target.value); setPage(0);}}>
          <option value="all">All managers</option><option value="ASSIGNED">Assigned</option><option value="UNASSIGNED">Unassigned</option><option value="NOT_AUTHORIZED">Not available</option>
        </select>}
        <button className="button button-secondary" onClick={clear}>Clear Filters</button>
      </div>
      {loading ? <LoadingState /> : error ? <button className="button button-secondary" onClick={() => {setLoading(true); void load();}}>Retry</button> : filtered.length === 0 ?
        <EmptyState icon={kind === "department" ? "building" : "briefcase"} title={"No " + label.toLowerCase() + "s found"} description="No matching records are available in your scope. Try changing the filters." /> :
        <div className="table-wrap"><table><thead><tr><th>{label}</th><th>Code</th>
          {kind === "department" && <><th>Department Manager</th><th>Employees</th><th>Teams</th></>}
          {kind === "position" && <th>Employees</th>}<th>Status</th><th className="align-right">Actions</th>
        </tr></thead><tbody>{filtered.slice(visiblePage * 10, visiblePage * 10 + 10).map(item => {
          const entry = directory.find(value => value.department.id === item.id);
          return <tr key={item.id}><td><strong>{item.name}</strong></td><td><span className="code-chip">{item.code}</span></td>
            {kind === "department" && <><td><ManagerLabel manager={entry?.manager} /></td><td>{entry?.employeeCount ?? "—"}</td><td>{entry?.teamCount ?? "—"}</td></>}
            {kind === "position" && <td title="Employee count definition pending approval">—</td>}
            <td><StatusBadge value={item.active ? "ACTIVE" : "INACTIVE"} /></td>
            <td><div className="row-actions">{(kind === "position" || organizationView) && <Link className="button button-ghost button-small" to={"/" + kind + "s/" + item.id}>View</Link>}
              {canUpdate(item) && <><button className="button button-ghost button-small" onClick={() => openForm(item)}>Edit</button>
                {item.active && <button className="button button-secondary button-small" onClick={()=>setDeactivating(item)}>Deactivate</button>}</>}
            </div></td></tr>;
        })}</tbody></table></div>}
    </section>
    {!loading && !error && filtered.length > 0 && <OrganizationPagination page={visiblePage} total={filtered.length} onPage={setPage} />}
      {deactivating&&<DeactivationDialog path={"/"+kind+"s/"+deactivating.id} onClose={()=>setDeactivating(null)} onSuccess={()=>{setDeactivating(null);setSuccess(label+" deactivated.");void load();}}/>}
      {editing && (editing === "new" ? canCreate : canUpdate(editing)) && (
        <Modal
          title={`${editing === "new" ? "Add" : "Edit"} ${label.toLowerCase()}`}
          description={
            editing === "new"
              ? `Create a new ${label.toLowerCase()} in PeopleBase.`
              : `Update ${editing.name}.`
          }
          onClose={() => !submitting && setEditing(null)}
        >
          <form onSubmit={submit} className="modal-form">
            <div className="form-grid">
              <label>
                <span>
                  Code <b>*</b>
                </span>
                <input
                  value={form.code}
                  onChange={(event) =>
                    setForm({ ...form, code: event.target.value })
                  }
                  maxLength={30}
                  pattern="[A-Za-z0-9_-]+"
                  required
                  autoFocus
                />
                {fieldErrors.code && (
                  <small className="field-error">{fieldErrors.code}</small>
                )}
              </label>
              <label>
                <span>
                  Name <b>*</b>
                </span>
                <input
                  value={form.name}
                  onChange={(event) =>
                    setForm({ ...form, name: event.target.value })
                  }
                  maxLength={150}
                  required
                />
                {fieldErrors.name && (
                  <small className="field-error">{fieldErrors.name}</small>
                )}
              </label>
              {kind === "position" && (
                <label>
                  <span>Responsibilities</span>
                  <textarea
                    value={form.responsibilities}
                    onChange={(event) =>
                      setForm({ ...form, responsibilities: event.target.value })
                    }
                    rows={3}
                  />
                  {fieldErrors.responsibilities && (
                    <small className="field-error">{fieldErrors.responsibilities}</small>
                  )}
                </label>
              )}
              <label className="field-full">
                <span>Description</span>
                <textarea
                  rows={4}
                  maxLength={500}
                  value={form.description}
                  onChange={(event) =>
                    setForm({ ...form, description: event.target.value })
                  }
                  placeholder={`What does this ${label.toLowerCase()} cover?`}
                />
                {fieldErrors.description && (
                  <small className="field-error">
                    {fieldErrors.description}
                  </small>
                )}
              </label>
            </div>
            {formError && <Alert>{formError} <button type="button" className="button button-secondary" disabled={submitting} onClick={() => {setEditing(null); void load();}}>Reload records</button></Alert>}
            <div className="modal-footer">
              <button
                type="button"
                className="button button-secondary"
                onClick={() => setEditing(null)}
                disabled={submitting}
              >
                Cancel
              </button>
              <button className="button button-primary" disabled={submitting}>
                {submitting ? (
                  <>
                    <span className="spinner spinner-light" />
                    Saving…
                  </>
                ) : (
                  `Save ${label.toLowerCase()}`
                )}
              </button>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}
