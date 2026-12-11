import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import type { FormEvent } from "react";
import { accessApi } from "../api/peoplebase";
import { errorMessage } from "../api/client";
import { Alert, LoadingState, PageHeader } from "../components/Common";
import { useAuth } from "../context/AuthContext";
import { organizationScope } from "../routes/permissions";
import type { AccessCatalog, DataScope, RoleDefinition } from "../types";

const scopes: DataScope[] = ["SELF", "TEAM", "DEPARTMENT", "ORGANIZATION"];

export function AccessPage() {
  const { can, refreshAccount } = useAuth();
  const canConfigureRole = can("role.configure", organizationScope);
  const [catalog, setCatalog] = useState<AccessCatalog>();
  const [editing, setEditing] = useState<RoleDefinition | "new">();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let active = true;
    accessApi.catalog().then((data) => { if (active) setCatalog(data); })
      .catch((failure) => { if (active) setError(errorMessage(failure)); });
    return () => { active = false; };
  }, []);

  async function save(work: () => Promise<unknown>) {
    setBusy(true);
    setError("");
    try {
      await work();
      setEditing(undefined);
      setCatalog(await accessApi.catalog());
      await refreshAccount();
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setBusy(false);
    }
  }

  function saveRole(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const previous = editing === "new" ? undefined : editing;
    void save(() => accessApi.saveRole(previous?.id ?? null, {
      code: String(data.get("code")), name: String(data.get("name")),
      description: String(data.get("description") ?? "").trim() || null,
      scope: data.get("scope") as DataScope, active: data.has("active"),
      permissions: data.getAll("permission").map(String), version: previous?.version, reason: String(data.get("reason")),
    }));
  }

  const role = editing === "new" ? undefined : editing;
  return (
    <div className="page">
      <PageHeader title="Roles & permissions" action={canConfigureRole && (
        <button className="button button-primary" onClick={() => setEditing("new")}>Create role</button>
      )} />
      {error && <Alert>{error}</Alert>}
      {!catalog && !error && <LoadingState />}
      {catalog && <>
        <section className="panel form-section">
          <div className="panel-heading"><h2>Additional roles</h2></div>
          <div className="table-wrap"><table className="employee-table">
            <thead><tr><th>Role</th><th>Default scope</th><th>Permissions</th><th>Status</th><th /></tr></thead>
            <tbody>{catalog.roles.map((entry) => <tr key={entry.id}>
              <td>{entry.name}<small className="table-secondary">{entry.code}</small></td>
              <td>{entry.scope}</td><td>{entry.permissions.join(", ") || "—"}</td><td>{entry.active ? "Active" : "Inactive"}</td>
              <td>{canConfigureRole && <button className="text-button" onClick={() => setEditing(entry)}>Edit</button>}</td>
            </tr>)}</tbody>
          </table></div>
        </section>
        {editing && canConfigureRole && <section className="panel form-section">
          <div className="panel-heading"><h2>{role ? role.name : "New role"}</h2></div>
          <form key={role?.id ?? "new"} className="modal-form" onSubmit={saveRole}>
            <div className="form-grid">
              <label><span>Code</span><input name="code" defaultValue={role?.code} pattern="[A-Z][A-Z0-9_]{0,49}" readOnly={!!role} required /></label>
              <label><span>Name</span><input name="name" defaultValue={role?.name} maxLength={150} required /></label>
              <label><span>Description</span><textarea name="description" defaultValue={role?.description ?? ""} maxLength={2000} /></label>
              <label><span>Default scope</span><select name="scope" defaultValue={role?.scope ?? "SELF"}>
                {scopes.map((scope) => <option key={scope}>{scope}</option>)}
              </select></label>
            </div>
            <label><span><input type="checkbox" name="active" defaultChecked={role?.active ?? true} /> Active</span></label>
            <fieldset><legend>Permissions</legend>
              {catalog.permissions.map((p) => <label key={p.code}>
                <span><input type="checkbox" name="permission" value={p.code} defaultChecked={role?.permissions.includes(p.code)} /> {p.code}</span>
              </label>)}
            </fieldset>
            <label><span>Reason</span><textarea name="reason" required maxLength={2000} /></label>
            <div className="row-actions">
              <button className="button button-primary" disabled={busy}>Save role</button>
              <button className="button button-secondary" type="button" onClick={() => setEditing(undefined)}>Cancel</button>
            </div>
          </form>
        </section>}
        <p><Link to="/management-levels">View Management Levels</Link></p>
      </>}
    </div>
  );
}
