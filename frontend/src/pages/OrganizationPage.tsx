import { useCallback, useEffect, useMemo, useState } from "react";
import type { FormEvent } from "react";
import { departmentApi, positionApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import {
  Alert,
  EmptyState,
  LoadingState,
  Modal,
  PageHeader,
  StatusBadge,
} from "../components/Common";
import { Icon } from "../components/Icon";
import { useAuth } from "../context/AuthContext";
import { organizationScope } from "../routes/permissions";
import type { Department, Position } from "../types";

type OrganizationItem = Department | Position;
type Kind = "department" | "position";

interface FormState {
  code: string;
  name: string;
  description: string;
  responsibilities: string;
}
const emptyForm: FormState = { code: "", name: "", description: "", responsibilities: "" };

export function OrganizationPage({ kind }: { kind: Kind }) {
  const { can } = useAuth();
  const [items, setItems] = useState<OrganizationItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [success, setSuccess] = useState("");
  const [search, setSearch] = useState("");
  const [statusFilter, setStatusFilter] = useState("all");
  const [editing, setEditing] = useState<OrganizationItem | "new" | null>(null);
  const [form, setForm] = useState<FormState>(emptyForm);
  const [formError, setFormError] = useState("");
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [submitting, setSubmitting] = useState(false);
  const canCreate = can(kind + ".create", organizationScope);
  const canUpdatePosition = can("position.update", organizationScope);
  const label = kind === "department" ? "Department" : "Position";
  const api = kind === "department" ? departmentApi : positionApi;

  const load = useCallback(async () => {
    try {
      setItems(await api.list());
    } catch (requestError) {
      setError(errorMessage(requestError));
    } finally {
      setLoading(false);
    }
  }, [api]);

  useEffect(() => {
    // Load the selected organization resource when this route mounts.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    void load();
  }, [load]);

  const filtered = useMemo(
    () =>
      items.filter((item) => {
        const matchesStatus =
          statusFilter === "all" || String(item.active) === statusFilter;
        const haystack =
          `${item.code} ${item.name} ${item.description || ""}`.toLowerCase();
        return matchesStatus && haystack.includes(search.trim().toLowerCase());
      }),
    [items, search, statusFilter],
  );

  const canUpdate = (item: OrganizationItem) =>
    "hrDepartment" in item ? item.canUpdate && can("department.update") : canUpdatePosition;
  const showActions = filtered.some(canUpdate);

  function openForm(item: OrganizationItem | "new") {
    setEditing(item);
    setForm(
      item === "new"
        ? emptyForm
        : {
            code: item.code,
            name: item.name,
            description: item.description || "",
            responsibilities:
              "responsibilities" in item ? (item.responsibilities ?? "") : "",
          },
    );
    setFormError("");
    setFieldErrors({});
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    setSubmitting(true);
    setFormError("");
    setFieldErrors({});
    const payload = {
      code: form.code,
      name: form.name,
      description: form.description.trim() || null,
    };
    try {
      if (kind === "department") {
        if (editing === "new") await departmentApi.create(payload);
        else if (editing) await departmentApi.update(editing.id, payload);
      } else {
        const positionPayload = {
          ...payload,
          responsibilities: form.responsibilities.trim() || null,
        };
        if (editing === "new") await positionApi.create(positionPayload);
        else if (editing) await positionApi.update(editing.id, positionPayload);
      }
      setSuccess(
        `${label} ${editing === "new" ? "created" : "updated"} successfully.`,
      );
      setEditing(null);
      await load();
    } catch (requestError) {
      setFormError(errorMessage(requestError));
      if (requestError instanceof ApiRequestError)
        setFieldErrors(requestError.fieldErrors);
    } finally {
      setSubmitting(false);
    }
  }

  async function toggleStatus(item: OrganizationItem) {
    const action = item.active ? "deactivate" : "activate";
    if (
      !window.confirm(
        `${action.charAt(0).toUpperCase() + action.slice(1)} ${item.name}?`,
      )
    )
      return;
    setError("");
    try {
      const updated = await api.updateStatus(item.id, !item.active);
      setItems((current) =>
        current.map((entry) => (entry.id === item.id ? updated : entry)),
      );
      setSuccess(`${label} ${action}d successfully.`);
    } catch (requestError) {
      setError(errorMessage(requestError));
    }
  }

  return (
    <div className="page">
      <PageHeader
        eyebrow="Organization"
        title={`${label}s`}
        description={
          kind === "department"
            ? "Build and maintain the teams that shape your organization."
            : "Maintain the catalog of positions and their responsibilities."
        }
        action={
          canCreate && (
            <button
              className="button button-primary"
              onClick={() => openForm("new")}
            >
              <Icon name="plus" /> Add {label.toLowerCase()}
            </button>
          )
        }
      />
      {error && <Alert onClose={() => setError("")}>{error}</Alert>}
      {success && (
        <Alert type="success" onClose={() => setSuccess("")}>
          {success}
        </Alert>
      )}
      <section className="panel list-panel">
        <div className="list-toolbar">
          <div className="search-box">
            <Icon name="search" />
            <input
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder={`Search ${label.toLowerCase()}s…`}
            />
          </div>
          <select
            value={statusFilter}
            onChange={(event) => setStatusFilter(event.target.value)}
            aria-label="Filter by status"
          >
            <option value="all">All statuses</option>
            <option value="true">Active</option>
            <option value="false">Inactive</option>
          </select>
        </div>
        {loading ? (
          <LoadingState />
        ) : filtered.length === 0 ? (
          <EmptyState
            icon={kind === "department" ? "building" : "briefcase"}
            title={`No ${label.toLowerCase()}s found`}
            description={
              search || statusFilter !== "all"
                ? "Try changing your search or filter."
                : canCreate ? `Create your first ${label.toLowerCase()} to get started.` : `No ${label.toLowerCase()}s are available in your scope.`
            }
          />
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>{label}</th>
                  <th>Code</th>
                  {kind === "position" && <th>Responsibilities</th>}
                  <th>Description</th>
                  <th>Status</th>
                  {showActions && <th className="align-right">Actions</th>}
                </tr>
              </thead>
              <tbody>
                {filtered.map((item) => (
                  <tr key={item.id}>
                    <td>
                      <div className="entity-cell">
                        <span className={`entity-icon ${kind}`}>
                          <Icon
                            name={
                              kind === "department" ? "building" : "briefcase"
                            }
                          />
                        </span>
                        <strong>{item.name}</strong>
                      </div>
                    </td>
                    <td>
                      <span className="code-chip">{item.code}</span>
                    </td>
                    {kind === "position" && (
                      <td>{"responsibilities" in item ? (item.responsibilities ?? "—") : "—"}</td>
                    )}
                    <td className="description-cell">
                      {item.description || "—"}
                    </td>
                    <td>
                      <StatusBadge
                        value={item.active ? "ACTIVE" : "INACTIVE"}
                      />
                    </td>
                    {showActions && (
                      <td className="align-right">
                        {canUpdate(item) && <div className="row-actions">
                          <button
                            className="button button-ghost button-small"
                            onClick={() => openForm(item)}
                          >
                            <Icon name="edit" /> Edit
                          </button>
                          <button
                            className={`button button-small ${item.active ? "button-danger-ghost" : "button-success-ghost"}`}
                            onClick={() => void toggleStatus(item)}
                          >
                            {item.active ? "Deactivate" : "Activate"}
                          </button>
                        </div>}
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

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
            {formError && <Alert>{formError}</Alert>}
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
