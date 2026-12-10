import { useEffect, useState } from "react";
import type { FormEvent } from "react";
import { Link } from "react-router-dom";
import { employeeApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, LoadingState, Modal, PageHeader } from "../components/Common";
import { EmployeeDetails } from "../components/EmployeeDetails";
import { Icon } from "../components/Icon";
import { useAuth } from "../context/AuthContext";
import type { Employee } from "../types";

export function ProfilePage() {
  const { account, can } = useAuth();
  const [employee, setEmployee] = useState<Employee | null>(null);
  const [loading, setLoading] = useState(Boolean(account?.employeeId));
  const [error, setError] = useState("");
  const [editing, setEditing] = useState(false);
  const [saving, setSaving] = useState(false);
  const [formError, setFormError] = useState("");
  const [saved, setSaved] = useState(false);
  const canEdit = can("employee.update_self", ["SELF"]);

  useEffect(() => {
    if (!account?.employeeId) return;
    let active = true;
    employeeApi
      .me()
      .then((data) => {
        if (active) setEmployee(data);
      })
      .catch((requestError: unknown) => {
        if (active) setError(errorMessage(requestError));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [account?.employeeId]);

  async function saveProfile(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!employee || saving) return;

    const fields = new FormData(event.currentTarget);
    const phone = String(fields.get("phone")).trim();
    const address = String(fields.get("address")).trim();
    const avatar = String(fields.get("avatarAssetId"));
    if (!phone || !address) {
      setFormError("Enter your phone number and address.");
      return;
    }
    setSaving(true);
    setFormError("");
    try {
      const updated = await employeeApi.updateMe({
        phone,
        address,
        avatarAssetId: avatar ? Number(avatar) : null,
        version: employee.version,
      });
      setEmployee(updated);
      setEditing(false);
      setSaved(true);
    } catch (requestError) {
      if (requestError instanceof ApiRequestError && requestError.status === 409) {
        const latest = await employeeApi.me().catch(() => null);
        if (latest) {
          setEmployee(latest);
          setEditing(false);
          setError("Your profile was updated elsewhere. Open the form again to review it before saving.");
          return;
        }
      }
      setFormError(errorMessage(requestError));
    } finally {
      setSaving(false);
    }
  }

  return (
    <div className="page">
      <PageHeader
        eyebrow="Personal workspace"
        title="My profile"
        action={<Link to="/change-password" className="button button-secondary">Change password</Link>}
        description="Your employee information and current organization placement."
      />
      {error && <Alert>{error}</Alert>}
      {saved && <Alert type="success">Profile updated.</Alert>}
      {!account?.employeeId ? (
        <section className="panel unlinked-profile">
          <span>
            <Icon name="shield" />
          </span>
          <h2>No employee profile linked</h2>
          <p>
            This administrator account is not linked to an employee profile. You
            can still manage the PeopleBase workspace with your current
            permissions.
          </p>
          <div className="account-facts">
            <div>
              <small>Username</small>
              <strong>{account?.username}</strong>
            </div>
            <div>
              <small>Additional roles</small>
              <strong>{account?.roles.join(", ") || "—"}</strong>
            </div>
            <div>
              <small>Account status</small>
              <strong>{account?.status}</strong>
            </div>
          </div>
        </section>
      ) : loading ? (
        <LoadingState label="Loading your profile…" />
      ) : (
        employee && (
          <EmployeeDetails
            employee={employee}
            systemRoles={account.roles}
            action={canEdit && (
              <button className="button button-primary" onClick={() => {
                setError("");
                setFormError("");
                setSaved(false);
                setEditing(true);
              }}>
                <Icon name="edit" /> Edit my profile
              </button>
            )}
          />
        )
      )}
      {employee && canEdit && editing && (
        <Modal title="Edit my profile" onClose={() => { if (!saving) setEditing(false); }}>
          <form className="modal-form" onSubmit={saveProfile}>
            {formError && <Alert>{formError}</Alert>}
            <label>
              <span>Phone</span>
              <input type="tel" name="phone" autoComplete="tel" defaultValue={employee.phone} maxLength={20} required disabled={saving} />
            </label>
            <label>
              <span>Address</span>
              <textarea name="address" autoComplete="street-address" defaultValue={employee.address} maxLength={500} required disabled={saving} />
            </label>
            <label>
              <span>Avatar image ID</span>
              <input
                type="number"
                name="avatarAssetId"
                min={1}
                max={Number.MAX_SAFE_INTEGER}
                step={1}
                defaultValue={employee.avatarAssetId ?? ""}
                aria-describedby="avatar-image-help"
                disabled={saving}
              />
            </label>
            <small id="avatar-image-help">Use an image uploaded by your account. Clear the ID to remove the avatar.</small>
            <div className="modal-footer">
              <button className="button button-secondary" type="button" onClick={() => setEditing(false)} disabled={saving}>Cancel</button>
              <button className="button button-primary" disabled={saving}>{saving ? "Saving…" : "Save changes"}</button>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}
