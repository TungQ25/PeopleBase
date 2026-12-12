import { formatNumber } from "../utils/format";
import { vi } from "../locale/vi.ts";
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
  const label = kind === "department" ? vi.people.departments : vi.people.positions;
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
      setSuccess(label + (editing === "new" ? " đã được tạo." : " đã được cập nhật."));
      setEditing(null); await load();
    } catch (requestError) {
      setFormError(errorMessage(requestError));
      if (requestError instanceof ApiRequestError) setFieldErrors(requestError.fieldMessages);
    } finally {setSubmitting(false);}
  }
  const clear = () => {setSearch(""); setStatusFilter("all"); setManagerFilter("all"); setPage(0);};
  return (<div className="page">
    <PageHeader eyebrow={vi.people.organization} title={label} description={kind === "department" ? "Quản lý phòng ban và cơ cấu tổ chức trong phạm vi được cấp quyền." : "Quản lý chức danh và trách nhiệm chuyên môn."}
      action={canCreate && <button className="button button-primary" onClick={() => openForm("new")}><Icon name="plus" />{vi.common.create} {label.toLowerCase()}</button>} />
    {error && <Alert>{error}</Alert>}
    {success && <Alert type="success" onClose={() => setSuccess("")}>{success}</Alert>}
    {kind === "position" && !loading && !error && <div className="org-summary">
      <div className="panel">Tổng số chức danh<strong>{formatNumber(items.length)}</strong></div>
      <div className="panel">Chức danh đang hoạt động<strong>{formatNumber(items.filter(item => item.active).length)}</strong></div>
      <div className="panel">Chức danh ngừng hoạt động<strong>{formatNumber(items.filter(item => !item.active).length)}</strong></div>
    </div>}
    <Alert type="info">{kind === "department" ? "Thông tin quản lý và nhân viên cần quyền riêng. Số nhân viên chỉ tính những hồ sơ có phân công hiện tại mà bạn được xem. Khi ngừng hoạt động, hệ thống kiểm tra tất cả ràng buộc." : "Chức danh mô tả công việc. Cấp quản lý, vai trò và quyền truy cập được quản lý riêng."}</Alert>
    <section className="panel list-panel">
      <div className="list-toolbar">
        <div className="search-box"><Icon name="search" /><input aria-label={"Tìm kiếm " + label.toLowerCase()} placeholder={"Tìm theo tên hoặc mã " + label.toLowerCase()} value={search} onChange={event => {setSearch(event.target.value); setPage(0);}} /></div>
        <select aria-label={vi.common.status} value={statusFilter} onChange={event => {setStatusFilter(event.target.value); setPage(0);}}><option value="all">{vi.common.allStatuses}</option><option value="true">{vi.common.active}</option><option value="false">{vi.common.inactive}</option></select>
        {kind === "department" && organizationView && <select aria-label={vi.people.manager} value={managerFilter} onChange={event => {setManagerFilter(event.target.value); setPage(0);}}>
          <option value="all">{vi.people.allManagers}</option><option value="ASSIGNED">{vi.people.assigned}</option><option value="UNASSIGNED">{vi.people.unassigned}</option><option value="NOT_AUTHORIZED">{vi.people.notAvailable}</option>
        </select>}
        <button className="button button-secondary" onClick={clear}>{vi.common.clearFilters}</button>
      </div>
      {loading ? <LoadingState /> : error ? <button className="button button-secondary" onClick={() => {setLoading(true); void load();}}>{vi.common.retry}</button> : filtered.length === 0 ?
        <EmptyState icon={kind === "department" ? "building" : "briefcase"} title={"Không tìm thấy " + label.toLowerCase()} description="Không có bản ghi phù hợp trong phạm vi của bạn. Hãy thử thay đổi bộ lọc." /> :
        <div className="table-wrap"><table><thead><tr><th>{label}</th><th>Mã</th>
          {kind === "department" && <><th>{vi.access.departmentManager}</th><th>{vi.people.employees}</th><th>{vi.people.teams}</th></>}
          {kind === "position" && <th>{vi.people.employees}</th>}<th>{vi.common.status}</th><th className="align-right">{vi.common.action}</th>
        </tr></thead><tbody>{filtered.slice(visiblePage * 10, visiblePage * 10 + 10).map(item => {
          const entry = directory.find(value => value.department.id === item.id);
          return <tr key={item.id}><td><strong>{item.name}</strong></td><td><span className="code-chip">{item.code}</span></td>
            {kind === "department" && <><td><ManagerLabel manager={entry?.manager} /></td><td>{entry?.employeeCount ?? "—"}</td><td>{entry?.teamCount ?? "—"}</td></>}
            {kind === "position" && <td title="Cách tính số nhân viên đang chờ phê duyệt">—</td>}
            <td><StatusBadge value={item.active ? "ACTIVE" : "INACTIVE"} /></td>
            <td><div className="row-actions">{(kind === "position" || organizationView) && <Link className="button button-ghost button-small" to={"/" + kind + "s/" + item.id}>{vi.common.view}</Link>}
              {canUpdate(item) && <><button className="button button-ghost button-small" onClick={() => openForm(item)}>{vi.common.edit}</button>
                {item.active && <button className="button button-secondary button-small" onClick={()=>setDeactivating(item)}>{vi.common.deactivate}</button>}</>}
            </div></td></tr>;
        })}</tbody></table></div>}
    </section>
    {!loading && !error && filtered.length > 0 && <OrganizationPagination page={visiblePage} total={filtered.length} onPage={setPage} />}
      {deactivating&&<DeactivationDialog path={"/"+kind+"s/"+deactivating.id} onClose={()=>setDeactivating(null)} onSuccess={()=>{setDeactivating(null);setSuccess(label+" đã ngừng hoạt động.");void load();}}/>}
      {editing && (editing === "new" ? canCreate : canUpdate(editing)) && (
        <Modal
          title={`${editing === "new" ? vi.common.create : vi.common.edit} ${label.toLowerCase()}`}
          description={
            editing === "new"
              ? `Thêm mới ${label.toLowerCase()} trong PeopleBase.`
              : `Cập nhật ${editing.name}.`
          }
          onClose={() => !submitting && setEditing(null)}
        >
          <form onSubmit={submit} className="modal-form">
            <div className="form-grid">
              <label>
                <span>
                  Mã <b>*</b>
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
                  Tên <b>*</b>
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
                  <span>Trách nhiệm</span>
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
                <span>{vi.common.description}</span>
                <textarea
                  rows={4}
                  maxLength={500}
                  value={form.description}
                  onChange={(event) =>
                    setForm({ ...form, description: event.target.value })
                  }
                  placeholder={`Mô tả ${label.toLowerCase()}`}
                />
                {fieldErrors.description && (
                  <small className="field-error">
                    {fieldErrors.description}
                  </small>
                )}
              </label>
            </div>
            {formError && <Alert>{formError} <button type="button" className="button button-secondary" disabled={submitting} onClick={() => {setEditing(null); void load();}}>Tải lại danh sách</button></Alert>}
            <div className="modal-footer">
              <button
                type="button"
                className="button button-secondary"
                onClick={() => setEditing(null)}
                disabled={submitting}
              >
                {vi.common.cancel}
              </button>
              <button className="button button-primary" disabled={submitting}>
                {submitting ? (
                  <>
                    <span className="spinner spinner-light" />
                    {vi.common.saving}
                  </>
                ) : (
                  `Lưu ${label.toLowerCase()}`
                )}
              </button>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}
