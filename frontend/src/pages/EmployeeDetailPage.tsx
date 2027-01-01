import { vi } from "../locale/vi.ts";
import { useEffect, useState } from "react";
import { EmployeeOnboarding } from "../components/EmployeeOnboarding";
import { LifecycleCasePanel } from "./lifecycle-tasks/LifecycleTasks";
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
  const [notice, setNotice] = useState(navigationState?.success ?? "");
  const [loading, setLoading] = useState(validId);
  const [error, setError] = useState(validId ? "" : "Mã nhân viên không hợp lệ.");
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
      {employee && canOpenRoute(account?.grants, "personnelChanges") &&
        <Link className="back-link" to={`/personnel-changes/history/${employee.id}`}>Lịch sử phân công</Link>}
      {employee && canOpenRoute(account?.grants,"personnelChanges") &&
        <Link className="back-link" to={"/resignations?search="+encodeURIComponent(employee.employeeCode)}>Tra cứu đơn nghỉ việc</Link>}
      {deliveryWarning && <Alert type="warning">{deliveryWarning}</Alert>}
      {notice && <Alert type="success">{notice}</Alert>}
      {error && <Alert>{error}</Alert>}
      {loading ? (
        <LoadingState label="Đang tải hồ sơ nhân viên…" />
      ) : (
        employee && <><EmployeeDetails employee={employee} onboarding={
          <EmployeeOnboarding key={employee.version} employee={employee} disabled={accountWorking}
            onSaved={(updated, message) => {
              setNotice(message);
              setDeliveryWarning("");
              setError("");
              setEmployee(updated.profileVisible ? updated : null);
            }}
            onReload={() => {
              setNotice("");
              setDeliveryWarning("");
              setEmployee(null);
              setLoading(true);
              void reloadEmployee().catch(cause => setError(errorMessage(cause))).finally(() => setLoading(false));
            }} />
        } linkPosition={canOpenRoute(account?.grants, "positions")} action={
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
        } /><LifecycleCasePanel employeeId={String(employee.id)} kind="ONBOARDING" /></>
      )}
    </div>
  );
}
