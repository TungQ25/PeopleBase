import { useEffect, useState } from "react";
import type { FormEvent } from "react";
import { Link, useLocation, useParams } from "react-router-dom";
import { accountApi, employeeApi } from "../api/peoplebase";
import { errorMessage } from "../api/client";
import { Alert, LoadingState, PageHeader } from "../components/Common";
import { EmployeeDetails } from "../components/EmployeeDetails";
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
  const { can } = useAuth();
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
  const [error, setError] = useState(validId ? "" : "Invalid employee ID.");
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
      else setNotice("Account profile saved.");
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
        setNotice("Activation email sent.");
      } else if (delivery === "UNSENT") {
        setDeliveryWarning("The activation email could not be sent. The account is still pending activation.");
      } else {
        setDeliveryWarning("");
        setNotice("A recent activation link may still be available. Review the current account status.");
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
      setNotice(openOnboardingForm === "join" ? "Actual join date confirmed." : "Onboarding closed.");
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
        <Icon name="arrowLeft" /> Back to employees
      </Link>
      <PageHeader
        eyebrow="Employee record"
        title="Employee profile"
        description="Review personal, employment, and organization details."
        action={
          employee?.actions.includes("EDIT_PROFILE") && can("employee.update") && (
            <Link
              to={`/employees/${employee.id}/edit`}
              className="button button-primary"
            >
              <Icon name="edit" /> Edit employee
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
          <div className="panel-heading"><h2>Onboarding</h2></div>
          {openOnboardingForm === null ? (
            <div className="row-actions">
              {canConfirmJoin && <button className="button button-secondary" disabled={working} onClick={() => setOnboarding("join")}>Confirm actual join date</button>}
              {canCancelOnboarding && <button className="button button-secondary" disabled={working} onClick={() => setOnboarding("cancel")}>Close onboarding</button>}
            </div>
          ) : (
            <form className="modal-form" onSubmit={submitOnboarding}>
              {openOnboardingForm === "join" && <label><span>Actual join date</span><input type="date" name="actualJoinDate" required /></label>}
              <label><span>Reason {openOnboardingForm === "join" && "(required for a late start)"}</span>
                <textarea name="reason" maxLength={2000} required={openOnboardingForm === "cancel"} />
              </label>
              <label><span>Evidence document ID {openOnboardingForm === "join" && "(required for a late start)"}</span>
                <input type="number" name="evidenceAssetId" min="1" step="1" required={openOnboardingForm === "cancel"} />
              </label>
              <div className="modal-footer">
                <button className="button button-secondary" type="button" disabled={working} onClick={() => setOnboarding(null)}>Cancel</button>
                <button className="button button-primary" disabled={working}>
                  {openOnboardingForm === "join" ? "Confirm join date" : "Record no-show or cancelled start"}
                </button>
              </div>
            </form>
          )}
        </section>
      )}
      {loading ? (
        <LoadingState label="Loading employee profile…" />
      ) : (
        employee && <EmployeeDetails employee={employee} action={
          employee.actions.includes("PROVISION_ACCOUNT") && can("account.provision") ? (
            <button className="button button-secondary" disabled={accountWorking} onClick={() => void provision()}>
              {accountWorking ? "Creating…" : "Create account"}
            </button>
          ) : employee.accountId !== null && employee.actions.includes("RESEND_ACTIVATION") && can("account.resend_activation") ? (
            <button className="button button-secondary" disabled={accountWorking} onClick={() => {
              if (employee.accountId !== null) void resendActivation(employee.accountId);
            }}>
              {accountWorking ? "Sending…" : "Resend activation"}
            </button>
          ) : null
        } />
      )}
    </div>
  );
}
