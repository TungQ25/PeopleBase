import { useRef, useState } from "react";
import type { FormEvent } from "react";
import { Link, Navigate, useLocation, useNavigate } from "react-router-dom";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, LoadingState } from "../components/Common";
import { AuthActionArrow, AuthLayout } from "../components/AuthLayout";
import userInput from "../assets/login/user-input.svg";
import shieldInput from "../assets/login/shield-input.svg";
import { postLoginPath } from "../routes/navigation";
import "./LoginPage.css";
import { useAuth } from "../context/AuthContext";

export function LoginPage() {
  const { account, isAuthenticated, isLoading, login, passwordChanged, sessionError } = useAuth();
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState("");
  const submittingRef = useRef(false);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const navigate = useNavigate();
  const location = useLocation();

  const from = (location.state as { from?: unknown } | null)?.from;
  if (isLoading) return <div className="app-loading"><LoadingState label="Restoring your session…" /></div>;
  if (isAuthenticated) return <Navigate to={passwordChanged ? "/dashboard" : postLoginPath(from, account?.grants, account?.navigationContext)} replace />;

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    if (submittingRef.current) return;
    if (!username.trim()) { setError("Enter your username."); return; }
    submittingRef.current = true;
    setSubmitting(true);
    setFieldErrors({});
    setError("");
    try {
      const account = await login(username.trim(), password);
      navigate(passwordChanged ? "/dashboard" : postLoginPath(from, account.grants, account.navigationContext), { replace: true });
    } catch (requestError) {
      setError(requestError instanceof ApiRequestError && requestError.status === 0
        ? "Cannot connect. Check your connection and try again."
        : requestError instanceof ApiRequestError && requestError.status >= 500
          ? "Sign in is temporarily unavailable. Please try again."
          : errorMessage(requestError));
      if (requestError instanceof ApiRequestError) setFieldErrors(requestError.fieldErrors);
    } finally {
      submittingRef.current = false;
      setSubmitting(false);
    }
  }

  return (
    <AuthLayout>
          <div className="login-intro">
            <p className="eyebrow">Human resource management</p>
            <h1>Welcome back</h1>
            <p>
              Sign in to manage your people, structure, and access — all in one place.
            </p>
          </div>
          {passwordChanged && <Alert type="success">Password saved. Sign in with your new password.</Alert>}
          {sessionError && <Alert>{sessionError}</Alert>}
          {error && <div id="login-error"><Alert>{error}</Alert></div>}
          <form onSubmit={handleSubmit} className="login-form" aria-busy={submitting}>
            <div>
              <label htmlFor="login-username">Username</label>
              <div className="input-with-icon">
                <img src={userInput} alt="" aria-hidden="true" />
                <input
                  id="login-username"
                  name="username"
                  aria-invalid={Boolean(fieldErrors.username)}
                  aria-describedby={error ? "login-error" : undefined}
                  autoFocus
                  autoComplete="username"
                  maxLength={100}
                  value={username}
                  onChange={(event) => setUsername(event.target.value)}
                  placeholder="Enter your username"
                  required
                />
              </div>
              {fieldErrors.username && <p className="field-error">{fieldErrors.username}</p>}
            </div>
            <div>
              <label htmlFor="login-password">Password</label>
              <div className="input-with-icon">
                <img src={shieldInput} alt="" aria-hidden="true" />
                <input
                  id="login-password"
                  name="password"
                  aria-invalid={Boolean(fieldErrors.password)}
                  aria-describedby={error ? "login-error" : undefined}
                  type={showPassword ? "text" : "password"}
                  autoComplete="current-password"
                  maxLength={100}
                  value={password}
                  onChange={(event) => setPassword(event.target.value)}
                  placeholder="Enter your password"
                  required
                />
                <button
                  type="button"
                  className="text-button password-toggle"
                  aria-label={showPassword ? "Hide password" : "Show password"}
                  aria-pressed={showPassword}
                  aria-controls="login-password"
                  onClick={() => setShowPassword((value) => !value)}
                >
                  {showPassword ? "Hide" : "Show"}
                </button>
              </div>
              {fieldErrors.password && <p className="field-error">{fieldErrors.password}</p>}
            </div>
            <div className="login-recovery"><Link to="/forgot-password">Forgot password?</Link></div>
            <button
              type="submit"
              className="button button-primary button-block"
              disabled={submitting}
            >
              {submitting ? (
                <>
                  <span className="spinner spinner-light" />
                  Signing in…
                </>
              ) : (
                <>
                  Sign in <AuthActionArrow />
                </>
              )}
            </button>
          </form>
    </AuthLayout>
  );
}
