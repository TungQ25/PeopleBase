import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { Link, useLocation, useNavigate } from "react-router-dom";
import { authApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, PageHeader } from "../components/Common";
import { useAuth } from "../context/AuthContext";

type Mode = "activate" | "request" | "reset" | "change";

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
  const titles = {
    activate: "Activate account", request: "Request password reset", reset: "Reset password", change: "Change password",
  };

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
  return (
    <main className="page form-page">
      <PageHeader title={titles[mode]} />
      {(error || Object.keys(fieldErrors).length > 0) && <div id="account-password-error"><Alert>
        {error}
        {Object.entries(fieldErrors).filter(([field]) => ["username", "token", "currentPassword", "password"].includes(field))
          .map(([field, message]) => <p key={field}>{message}</p>)}
      </Alert></div>}
      {displayedNotice && <Alert type="success">{displayedNotice}</Alert>}
      {missing && !displayedNotice && <Alert>This link is missing or invalid. Open the complete link received by email.</Alert>}
      {!displayedNotice && !missing && (
        <form className="panel form-section modal-form" onSubmit={submit} aria-busy={saving}
          aria-describedby={error ? "account-password-error" : undefined}>
          {mode === "request" ? (
            <label><span>Username</span><input name="username" autoComplete="username" maxLength={100}
              disabled={saving} aria-invalid={Boolean(fieldErrors.username)} required /></label>
          ) : (
            <>
              {mode === "change" && <label><span>Current password</span><input name="current" type="password"
                autoComplete="current-password" maxLength={72} disabled={saving}
                aria-invalid={Boolean(fieldErrors.currentPassword)} required /></label>}
              <label><span>New password</span><input name="password" type="password" autoComplete="new-password"
                minLength={6} maxLength={72} disabled={saving} aria-invalid={Boolean(fieldErrors.password)} required /></label>
              <label><span>Confirm password</span><input name="confirmation" type="password" autoComplete="new-password"
                minLength={6} maxLength={72} disabled={saving} required /></label>
            </>
          )}
          <button className="button button-primary" disabled={saving}>{saving ? "Submitting…" : titles[mode]}</button>
        </form>
      )}
      <Link to="/login">Back to sign in</Link>
    </main>
  );
}
