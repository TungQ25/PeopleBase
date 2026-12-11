import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { Link, useLocation, useNavigate } from "react-router-dom";
import { authApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, PageHeader } from "../components/Common";
import { AuthActionArrow, AuthLayout } from "../components/AuthLayout";
import { useAuth } from "../context/AuthContext";
import userInput from "../assets/login/user-input.svg";
import shieldInput from "../assets/login/shield-input.svg";
import "./AccountPasswordPage.css";

type Mode = "activate" | "request" | "reset" | "change";

const copy = {
  activate: { title: "Activate your account", introduction: "Set your password using the activation link sent to your personal email.", action: "Activate account" },
  request: { title: "Forgot your password?", introduction: "Enter your username to request password reset instructions.", action: "Send reset link" },
  reset: { title: "Reset your password", introduction: "Set a new password using your password reset link.", action: "Reset password" },
  change: { title: "Change Password", introduction: "Update the password for your signed-in account.", action: "Change password" },
};

function PasswordField({ mode, name, label, placeholder, disabled, error, first = false }: {
  mode: Mode; name: "current" | "password" | "confirmation"; label: string; placeholder: string;
  disabled: boolean; error?: string; first?: boolean;
}) {
  const [visible, setVisible] = useState(false);
  const id = `${mode}-${name}`;
  return <div className={mode === "change" ? "security-field" : "auth-field"}>
    <label htmlFor={id}>{label}</label>
    <div className={mode === "change" ? "security-password-control" : "input-with-icon auth-password-control"}>
      {mode !== "change" && <img src={shieldInput} alt="" aria-hidden="true" />}
      <input id={id} name={name} type={visible ? "text" : "password"} placeholder={placeholder}
        autoComplete={name === "current" ? "current-password" : "new-password"}
        minLength={name === "current" ? undefined : 6} maxLength={72} required disabled={disabled}
        autoFocus={first} aria-invalid={Boolean(error)}
        aria-describedby={`${mode}-password-guidance${error ? ` ${id}-error` : ""}`} />
      <button type="button" className={"text-button " + (mode === "change" ? "security-password-toggle" : "password-toggle")} disabled={disabled}
        aria-label={`${visible ? "Hide" : "Show"} ${label.toLowerCase()}`} aria-pressed={visible} aria-controls={id}
        onClick={() => setVisible((value) => !value)}>{visible ? "Hide" : "Show"}</button>
    </div>
    {error && <p id={`${id}-error`} className="field-error">{error}</p>}
  </div>;
}

function emailToken() {
  const values = new URLSearchParams(window.location.hash.slice(1)).getAll("token");
  return values.length === 1 && /^[A-Za-z0-9_-]{43}$/.test(values[0]) ? values[0] : "";
}

function removeEmailFragment() {
  if (!window.location.hash) return;
  const { pathname, search } = window.location;
  window.history.replaceState(window.history.state, "", pathname + search);
}

export function AccountPasswordPage({ mode }: { mode: Mode }) {
  const fromEmail = mode === "activate" || mode === "reset";
  const navigate = useNavigate();
  const [link, setLink] = useState(() => ({ token: fromEmail ? emailToken() : "", revision: 0 }));

  useEffect(() => {
    if (!fromEmail) return;
    if (window.location.hash) {
      removeEmailFragment();
      navigate(window.location.pathname + window.location.search, { replace: true, state: null });
    }
    const followLink = () => {
      if (!window.location.hash) return;
      const token = emailToken();
      removeEmailFragment();
      navigate(window.location.pathname + window.location.search, { replace: true, state: null });
      setLink((current) => ({ token, revision: current.revision + 1 }));
    };
    window.addEventListener("hashchange", followLink);
    return () => window.removeEventListener("hashchange", followLink);
  }, [fromEmail, navigate]);

  return <AccountPasswordForm key={link.revision} mode={mode} token={link.token} />;
}

function AccountPasswordForm({ mode, token }: { mode: Mode; token: string }) {
  const location = useLocation();
  const navigate = useNavigate();
  const savedMessage = "Password saved. Sign in with your new password.";
  const [notice, setNotice] = useState("");
  const displayedNotice = notice || (mode === "reset" &&
    (location.state as { accountSecuritySaved?: string } | null)?.accountSecuritySaved === mode ? savedMessage : "");
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);
  const savingRef = useRef(false);
  const activeRef = useRef(true);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const { changePassword, retrySession } = useAuth();
  useEffect(() => {
    activeRef.current = true;
    return () => { activeRef.current = false; };
  }, []);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (savingRef.current) return;
    const element = event.currentTarget;
    const form = new FormData(event.currentTarget);
    const password = String(form.get("password") ?? "");
    setFieldErrors({});
    setError("");
    if (mode !== "request" && password !== form.get("confirmation")) {
      setError("The passwords do not match.");
      return;
    }
    if (mode !== "request" && /^[\p{White_Space}\uFEFF]*$/u.test(password)) {
      setError("The new password must not contain only whitespace.");
      return;
    }
    if (mode !== "request" && Array.from(password).length < 6) {
      setError("The new password must contain at least 6 characters.");
      return;
    }
    if (mode !== "request" && new TextEncoder().encode(password).length > 72) {
      setError("The new password must be at most 72 UTF-8 bytes.");
      return;
    }
    savingRef.current = true;
    setSaving(true);
    try {
      switch (mode) {
        case "activate": await authApi.activate(token, password); break;
        case "request": await authApi.requestReset(String(form.get("username")).trim()); break;
        case "reset": await authApi.resetPassword(token, password); break;
        case "change":
          await changePassword(String(form.get("current")), password);
          return;
      }
      if (!activeRef.current) return;
      element.reset();
      setNotice(mode === "request"
        ? "If the account is eligible, reset instructions will be sent to its personal email."
        : savedMessage);
      if (mode === "reset") {
        // The session provider remounts its children when the account changes.
        // Keep only the success marker in route state, never the email token.
        navigate(location.pathname + location.search, { replace: true, state: { accountSecuritySaved: mode } });
        await retrySession();
      }
    } catch (failure) {
      if (!activeRef.current) return;
      setError(failure instanceof ApiRequestError && failure.status === 0
        ? "Cannot connect. Check your connection and try again."
        : failure instanceof ApiRequestError && failure.status >= 500
          ? "Account security is temporarily unavailable. Please try again."
          : errorMessage(failure));
      if (failure instanceof ApiRequestError && failure.status < 500) setFieldErrors(failure.fieldErrors);
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  }

  const missing = (mode === "activate" || mode === "reset") && !token;
  const feedback = <>
      {(error || fieldErrors.token) && <div id="account-password-error"><Alert>
        {error}
        {fieldErrors.token && <p>{fieldErrors.token}</p>}
      </Alert></div>}
      {displayedNotice && <Alert type="success">{displayedNotice}</Alert>}
      {missing && !displayedNotice && <Alert>This link is missing or invalid. Open the complete link received by email.</Alert>}
  </>;
  const passwordForm = !displayedNotice && !missing && (
        <form className={mode === "change" ? "panel security-form security-change-form" : "login-form"}
          onSubmit={submit} aria-busy={saving} aria-describedby={error ? "account-password-error" : undefined}>
          {mode === "change" && <h2>Account security</h2>}
          <div className="security-credentials">
          {mode === "request" ? (
            <div>
              <label htmlFor="reset-username">Username</label>
              <div className="input-with-icon">
                <img src={userInput} alt="" aria-hidden="true" />
                <input id="reset-username" name="username" placeholder="Enter your username" autoComplete="username"
                  maxLength={100} disabled={saving} aria-invalid={Boolean(fieldErrors.username)}
                  aria-describedby={`reset-privacy${fieldErrors.username ? " reset-username-error" : ""}`} required autoFocus />
              </div>
              {fieldErrors.username && <p id="reset-username-error" className="field-error">{fieldErrors.username}</p>}
            </div>
          ) : (
            <>
              {mode === "change" && <PasswordField mode={mode} name="current" label="Current Password"
                placeholder="Enter current password" disabled={saving} error={fieldErrors.currentPassword} first />}
              <PasswordField mode={mode} name="password" label="New Password" placeholder="Enter new password"
                disabled={saving} error={fieldErrors.password} first={mode !== "change"} />
              <PasswordField mode={mode} name="confirmation" label="Confirm Password" placeholder="Confirm new password"
                disabled={saving} />
            </>
          )}
          </div>
          {mode === "request"
            ? <p id="reset-privacy" className="security-guidance">If an eligible account matches, reset instructions will be sent.</p>
            : <p id={`${mode}-password-guidance`} className="security-guidance">Use at least 6 characters and at most 72 UTF-8 bytes. A password cannot contain only whitespace.</p>}
          <div className={mode === "change" ? "security-actions" : undefined}>
            {mode === "change" && <button type="button" className="button button-secondary" disabled={saving}
              onClick={() => navigate("/profile")}>Cancel</button>}
            <button type="submit" className={"button button-primary" + (mode !== "change" ? " button-block" : "")} disabled={saving}>
              {saving ? <><span className="spinner spinner-light" />Submitting…</> : <>{copy[mode].action}{mode !== "change" && <AuthActionArrow />}</>}
            </button>
          </div>
        </form>
  );

  if (mode === "change") return <div className="page account-security-page">
    <p className="security-breadcrumb">Account / Change Password</p>
    <PageHeader title={copy.change.title} description={copy.change.introduction} />
    {feedback}{passwordForm}
  </div>;

  return <AuthLayout mode={mode}>
    <div className="login-intro">
      <p className="eyebrow">Human resource management</p>
      <h1>{copy[mode].title}</h1>
      <p>{copy[mode].introduction}</p>
    </div>
    {feedback}{passwordForm}
    <Link to="/login" className="security-return">Back to sign in</Link>
  </AuthLayout>;
}
