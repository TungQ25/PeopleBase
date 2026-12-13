import { vi } from "../locale/vi.ts";
import { useEffect, useState } from "react";
import type { FormEvent } from "react";
import { Link, useLocation, useParams } from "react-router-dom";
import { accountApi, employeeApi } from "../api/peoplebase";
import { errorMessage } from "../api/client";
import { Alert, LoadingState, PageHeader } from "../components/Common";
import { EmployeeDetails } from "../components/EmployeeDetails";
import { canOpenRoute } from "../routes/permissions";
import { useAuth } from "../context/AuthContext";
import { Icon } from "../components/Icon";
import type { Employee } from "../types";

interface DetailState {
  success?: string;
  provisioningWarning?: string | null;
}

export function EmployeeDetailPage() {
  const { id } = useParams();
  return <EmployeeDetail key={id} employeeId={Number(id)} />;
}

function EmployeeDetail({ employeeId }: { employeeId: number }) {
  const { account, can } = useAuth();
  const validId = Number.isSafeInteger(employeeId) && employeeId > 0;
  const location = useLocation();
  const navigationState = location.state as DetailState | null;
  const [employee, setEmployee] = useState<Employee | null>(null);
  const [accountWorking, setAccountWorking] = useState(false);
  const [deliveryWarning, setDeliveryWarning] = useState(navigationState?.provisioningWarning ?? "");
  const [notice, setNotice] = useState("");
  const [onboarding, setOnboarding] = useState<"join" | "cancel" | null>(null);
  const [working, setWorking] = useState(false);
  const [loading, setLoading] = useState(validId);
  const [error, setError] = useState(validId ? "" : "Mã nhân viên không hợp lệ.");
  const canConfirmJoin = employee?.actions.includes("CONFIRM_JOIN") && can("employee.confirm_join");
  const canCancelOnboarding = employee?.actions.includes("CANCEL_ONBOARDING") && can("employee.cancel_onboarding");
  const openOnboardingForm = (onboarding === "join" && canConfirmJoin) || (onboarding === "cancel" && canCancelOnboarding)
    ? onboarding : null;

  useEffect(() => {
    let active = true;
    if (!validId) return;
    employeeApi
      .get(employeeId)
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
  }, [employeeId, validId]);

  async function reloadEmployee() {
    try {
      setEmployee(await employeeApi.get(employeeId));
    } catch (requestError) {
      setEmployee(null);
      throw requestError;
    }
  }

  async function provision() {
    setAccountWorking(true);
    setDeliveryWarning("");
    setNotice("");
    setError("");
    try {
      const result = await employeeApi.provision(employeeId);
      if (result.provisioningWarning) setDeliveryWarning(result.provisioningWarning);
      else setNotice("Đã lưu thông tin tài khoản.");
      await reloadEmployee();
    } catch (requestError) {
      setError(errorMessage(requestError));
    } finally {
      setAccountWorking(false);
    }
  }

  async function resendActivation(accountId: number) {
    setAccountWorking(true);
    setNotice("");
    setError("");
    try {
      const { delivery } = await accountApi.resend(accountId);
      if (delivery === "SENT") {
        setDeliveryWarning("");
        setNotice("Đã gửi email kích hoạt.");
      } else if (delivery === "UNSENT") {
        setDeliveryWarning("Không gửi được email kích hoạt. Tài khoản vẫn đang chờ kích hoạt.");
      } else {
        setDeliveryWarning("");
        setNotice("Liên kết kích hoạt gần đây có thể vẫn còn hiệu lực. Hãy kiểm tra trạng thái tài khoản.");
        await reloadEmployee();
      }
    } catch (requestError) {
      setError(errorMessage(requestError));
    } finally {
      setAccountWorking(false);
    }
  }

  async function submitOnboarding(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (openOnboardingForm === null) return;
    const data = new FormData(event.currentTarget);
    const actualJoinDate = String(data.get("actualJoinDate") ?? "");
    const reason = String(data.get("reason") ?? "").trim();
    const evidence = data.get("evidenceAssetId");
    setWorking(true);
    setError("");
    setNotice("");
    try {
      if (openOnboardingForm === "join") {
        await employeeApi.confirmJoin(employeeId, {
          actualJoinDate, reason: reason || undefined, evidenceAssetId: evidence ? Number(evidence) : undefined,
        });
      } else {
        await employeeApi.cancelOnboarding(employeeId, { reason, evidenceAssetId: Number(evidence) });
      }
      setNotice(openOnboardingForm === "join" ? "Đã xác nhận ngày nhận việc thực tế." : "Đã kết thúc tiếp nhận nhân viên.");
      setOnboarding(null);
      await reloadEmployee();
    } catch (requestError) {
      setError(errorMessage(requestError));
    } finally {
      setWorking(false);
    }
  }

  return (
    <div className="page">
      <Link to="/employees" className="back-link">
        <Icon name="arrowLeft" /> Quay lại danh sách nhân viên
      </Link>
      <PageHeader
        eyebrow={vi.people.employeeProfile}
        title={vi.people.employeeProfile}
        description="Xem thông tin cá nhân, công việc và cơ cấu tổ chức."
        action={
          employee?.actions?.includes("EDIT_PROFILE") && can("employee.update") && (
            <Link
              to={`/employees/${employee.id}/edit`}
              className="button button-primary"
            >
              <Icon name="edit" /> Chỉnh sửa nhân viên
            </Link>
          )
        }
      />
      {navigationState?.success && (
        <Alert type="success">{navigationState.success}</Alert>
      )}
      {deliveryWarning && <Alert type="warning">{deliveryWarning}</Alert>}
      {notice && <Alert type="success">{notice}</Alert>}
      {error && <Alert>{error}</Alert>}
      {(canConfirmJoin || canCancelOnboarding) && (
        <section className="panel form-section">
          <div className="panel-heading"><h2>{vi.people.onboarding}</h2></div>
          {openOnboardingForm === null ? (
            <div className="row-actions">
              {canConfirmJoin && <button className="button button-secondary" disabled={working} onClick={() => setOnboarding("join")}>Xác nhận ngày nhận việc thực tế</button>}
              {canCancelOnboarding && <button className="button button-secondary" disabled={working} onClick={() => setOnboarding("cancel")}>Kết thúc tiếp nhận</button>}
            </div>
          ) : (
            <form className="modal-form" onSubmit={submitOnboarding}>
              {openOnboardingForm === "join" && <label><span>{vi.people.actualJoinDate}</span><input type="date" name="actualJoinDate" required /></label>}
              <label><span>{vi.common.reason} {openOnboardingForm === "join" && "(bắt buộc nếu nhận việc muộn)"}</span>
                <textarea name="reason" maxLength={2000} required={openOnboardingForm === "cancel"} />
              </label>
              <label><span>Mã tài liệu minh chứng {openOnboardingForm === "join" && "(bắt buộc nếu nhận việc muộn)"}</span>
                <input type="number" name="evidenceAssetId" min="1" step="1" required={openOnboardingForm === "cancel"} />
              </label>
              <div className="modal-footer">
                <button className="button button-secondary" type="button" disabled={working} onClick={() => setOnboarding(null)}>{vi.common.cancel}</button>
                <button className="button button-primary" disabled={working}>
                  {openOnboardingForm === "join" ? "Xác nhận ngày nhận việc" : "Ghi nhận trường hợp không đến nhận việc hoặc hủy nhận việc"}
                </button>
              </div>
            </form>
          )}
        </section>
      )}
      {loading ? (
        <LoadingState label="Đang tải hồ sơ nhân viên…" />
      ) : (
        employee && <EmployeeDetails employee={employee} linkPosition={canOpenRoute(account?.grants, "positions")} action={
          employee.actions.includes("PROVISION_ACCOUNT") && can("account.provision") ? (
            <button className="button button-secondary" disabled={accountWorking} onClick={() => void provision()}>
              {accountWorking ? "Đang tạo…" : "Thêm mới tài khoản"}
            </button>
          ) : employee.accountId !== null && employee.actions.includes("RESEND_ACTIVATION") && can("account.resend_activation") ? (
            <button className="button button-secondary" disabled={accountWorking} onClick={() => {
              if (employee.accountId !== null) void resendActivation(employee.accountId);
            }}>
              {accountWorking ? vi.common.sending : vi.access.resendActivation}
            </button>
          ) : null
        } />
      )}
    </div>
  );
}
