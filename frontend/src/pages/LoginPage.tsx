import { useRef, useState } from "react";
import type { FormEvent } from "react";
import { Navigate, useLocation, useNavigate } from "react-router-dom";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, LoadingState } from "../components/Common";
import userInput from "../assets/login/user-input.svg";
import shieldInput from "../assets/login/shield-input.svg";
import arrowLine from "../assets/login/arrow-line.svg";
import arrowHead from "../assets/login/arrow-head.svg";
import promiseDot from "../assets/login/promise-dot.svg";
import orbitOuter from "../assets/login/orbit-outer.svg";
import orbitInner from "../assets/login/orbit-inner.svg";
import employeeTile from "../assets/login/employee-tile.svg";
import employeeIcon from "../assets/login/employee-icon.svg";
import employeeDot from "../assets/login/employee-dot.svg";
import organizationTile from "../assets/login/organization-tile.svg";
import organizationIcon from "../assets/login/organization-icon.svg";
import organizationDot from "../assets/login/organization-dot.svg";
import accessTile from "../assets/login/access-tile.svg";
import accessIcon from "../assets/login/access-icon.svg";
import accessDot from "../assets/login/access-dot.svg";
import { postLoginPath } from "../routes/permissions";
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
  if (isAuthenticated) return <Navigate to={passwordChanged ? "/dashboard" : postLoginPath(from, account?.grants)} replace />;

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
      navigate(passwordChanged ? "/dashboard" : postLoginPath(from, account.grants), { replace: true });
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
    <div className="login-page auth01-login">
      <section className="login-panel">
        <div className="brand login-brand">
          <span className="brand-mark">P</span>
          <span>
            People<span>Base</span>
          </span>
        </div>
        <div className="login-content">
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
                  Sign in <span className="login-arrow" aria-hidden="true"><img className="arrow-line" src={arrowLine} alt="" /><img className="arrow-head" src={arrowHead} alt="" /></span>
                </>
              )}
            </button>
          </form>
        </div>
      </section>
      <aside className="login-visual">
        <div className="visual-copy">
          <span className="visual-pill">
            <img src={promiseDot} alt="" aria-hidden="true" /> People, organized.
          </span>
          <h2>A clear home for your growing team.</h2>
          <p>
            Keep employee records, departments, positions, and system access
            connected without the clutter.
          </p>
        </div>
        <div className="people-stack" aria-hidden="true">
          <div className="person-card person-one">
            <span className="person-avatar"><img className="tile-background" src={employeeTile} alt="" /><img className="feature-icon" src={employeeIcon} alt="" /></span>
            <span>
              <strong>Employee records</strong>
              <small>Profiles and employment status</small>
            </span>
            <img className="online-dot" src={employeeDot} alt="" />
          </div>
          <div className="person-card person-two">
            <span className="person-avatar"><img className="tile-background" src={organizationTile} alt="" /><img className="feature-icon" src={organizationIcon} alt="" /></span>
            <span>
              <strong>Organization</strong>
              <small>Departments and positions</small>
            </span>
            <img className="online-dot" src={organizationDot} alt="" />
          </div>
          <div className="person-card person-three">
            <span className="person-avatar"><img className="tile-background" src={accessTile} alt="" /><img className="feature-icon" src={accessIcon} alt="" /></span>
            <span>
              <strong>Access control</strong>
              <small>Accounts and system roles</small>
            </span>
            <img className="online-dot" src={accessDot} alt="" />
          </div>
          <img className="orbit orbit-one" src={orbitOuter} alt="" />
          <img className="orbit orbit-two" src={orbitInner} alt="" />
        </div>
        <p className="visual-footer">
          PeopleBase <span>•</span> Foundation workspace
        </p>
      </aside>
    </div>
  );
}
