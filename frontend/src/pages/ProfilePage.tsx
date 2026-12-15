import { displayCode, roleLabel } from "../locale/labels.ts";
import { vi } from "../locale/vi.ts";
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
      setFormError("Nhập số điện thoại và địa chỉ.");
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
          setError("Hồ sơ vừa được cập nhật ở nơi khác. Hãy mở lại biểu mẫu để kiểm tra trước khi lưu.");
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
        eyebrow="Không gian cá nhân"
        title={vi.access.myProfile}
        action={<Link to="/change-password" className="button button-secondary">{vi.access.changePassword}</Link>}
        description="Thông tin nhân viên và đơn vị công tác hiện tại của bạn."
      />
      {error && <Alert>{error}</Alert>}
      {saved && <Alert type="success">Đã cập nhật hồ sơ.</Alert>}
      {!account?.employeeId ? (
        <section className="panel unlinked-profile">
          <span>
            <Icon name="shield" />
          </span>
          <h2>Chưa liên kết hồ sơ nhân viên</h2>
          <p>
            Tài khoản quản trị này chưa liên kết với hồ sơ nhân viên. Bạn vẫn có thể quản lý PeopleBase theo quyền hiện có.
          </p>
          <div className="account-facts">
            <div>
              <small>{vi.access.username}</small>
              <strong>{account?.username}</strong>
            </div>
            <div>
              <small>Vai trò bổ sung</small>
              <strong>{account?.roles.map(code => roleLabel(code)).join(", ") || "—"}</strong>
            </div>
            <div>
              <small>{vi.access.accountStatus}</small>
              <strong>{account && displayCode(account.status)}</strong>
            </div>
          </div>
        </section>
      ) : loading ? (
        <LoadingState label="Đang tải hồ sơ của bạn…" />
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
                <Icon name="edit" /> Chỉnh sửa hồ sơ của tôi
              </button>
            )}
          />
        )
      )}
      {employee && canEdit && editing && (
        <Modal title="Chỉnh sửa hồ sơ của tôi" onClose={() => { if (!saving) setEditing(false); }}>
          <form className="modal-form" onSubmit={saveProfile}>
            {formError && <Alert>{formError}</Alert>}
            <label>
              <span>{vi.people.phone}</span>
              <input type="tel" name="phone" autoComplete="tel" defaultValue={employee.phone} maxLength={20} required disabled={saving} />
            </label>
            <label>
              <span>{vi.people.address}</span>
              <textarea name="address" autoComplete="street-address" defaultValue={employee.address} maxLength={500} required disabled={saving} />
            </label>
            <label>
              <span>Mã ảnh đại diện</span>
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
            <small id="avatar-image-help">Dùng ảnh do tài khoản của bạn tải lên. Xóa mã để gỡ ảnh đại diện.</small>
            <div className="modal-footer">
              <button className="button button-secondary" type="button" onClick={() => setEditing(false)} disabled={saving}>{vi.common.cancel}</button>
              <button className="button button-primary" disabled={saving}>{saving ? vi.common.saving : vi.common.saveChanges}</button>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}
