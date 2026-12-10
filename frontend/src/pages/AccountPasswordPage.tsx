import { useEffect, useState } from "react";
import type { FormEvent } from "react";
import { Link } from "react-router-dom";
import { authApi } from "../api/peoplebase";
import { errorMessage } from "../api/client";
import { Alert, PageHeader } from "../components/Common";
import { useAuth } from "../context/AuthContext";

type Mode = "activate" | "request" | "reset" | "change";

function emailToken() {
  return new URLSearchParams(window.location.hash.slice(1)).get("token") ?? "";
}

function removeEmailFragment() {
  if (!window.location.hash) return;
  const { pathname, search } = window.location;
  window.history.replaceState(window.history.state, "", pathname + search);
}

export function AccountPasswordPage({ mode }: { mode: Mode }) {
  const fromEmail = mode === "activate" || mode === "reset";
  const [link, setLink] = useState(() => ({ token: fromEmail ? emailToken() : "", revision: 0 }));

  useEffect(() => {
    if (!fromEmail) return;
    removeEmailFragment();
    const followLink = () => {
      if (!window.location.hash) return;
      const token = emailToken();
      removeEmailFragment();
      setLink((current) => current.token === token ? current : { token, revision: current.revision + 1 });
    };
    window.addEventListener("hashchange", followLink);
    return () => window.removeEventListener("hashchange", followLink);
  }, [fromEmail]);

  return <AccountPasswordForm key={link.revision} mode={mode} token={link.token} />;
}

function AccountPasswordForm({ mode, token }: { mode: Mode; token: string }) {
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);
  const { changePassword } = useAuth();
  const titles = {
    activate: "Activate account", request: "Request password reset", reset: "Reset password", change: "Change password",
  };

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const password = String(form.get("password") ?? "");
    if (mode !== "request" && password !== form.get("confirmation")) {
      setError("The passwords do not match.");
      return;
    }
    setSaving(true);
    setError("");
    try {
      switch (mode) {
        case "activate": await authApi.activate(token, password); break;
        case "request": await authApi.requestReset(String(form.get("username"))); break;
        case "reset": await authApi.resetPassword(token, password); break;
        case "change":
          await changePassword(String(form.get("current")), password);
          return;
      }
      setNotice(mode === "request"
        ? "If the account is eligible, reset instructions will be sent to its personal email."
        : "Password saved. Sign in with your new password.");
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setSaving(false);
    }
  }

  const missing = (mode === "activate" || mode === "reset") && !token;
  return (
    <main className="page form-page">
      <PageHeader title={titles[mode]} />
      {error && <Alert>{error}</Alert>}
      {notice && <Alert type="success">{notice}</Alert>}
      {missing && <Alert>Open the link received by email.</Alert>}
      {!notice && !missing && (
        <form className="panel form-section modal-form" onSubmit={submit}>
          {mode === "request" ? (
            <label><span>Username</span><input name="username" autoComplete="username" maxLength={100} required /></label>
          ) : (
            <>
              {mode === "change" && <label><span>Current password</span><input name="current" type="password" autoComplete="current-password" required /></label>}
              <label><span>New password</span><input name="password" type="password" autoComplete="new-password" maxLength={72} required /></label>
              <label><span>Confirm password</span><input name="confirmation" type="password" autoComplete="new-password" maxLength={72} required /></label>
            </>
          )}
          <button className="button button-primary" disabled={saving}>{saving ? "Submitting…" : titles[mode]}</button>
        </form>
      )}
      <Link to="/login">Back to sign in</Link>
    </main>
  );
}
