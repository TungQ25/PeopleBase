import { useState } from "react";
import type { FormEvent } from "react";
import { Link, Navigate, useLocation, useNavigate } from "react-router-dom";
import { API_BASE_URL, errorMessage } from "../api/client";
import { Alert } from "../components/Common";
import { Icon } from "../components/Icon";
import { useAuth } from "../context/AuthContext";

export function LoginPage() {
  const { isAuthenticated, login, passwordChanged } = useAuth();
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState("");
  const navigate = useNavigate();
  const location = useLocation();

  if (isAuthenticated) return <Navigate to="/dashboard" replace />;

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    setSubmitting(true);
    setError("");
    try {
      await login(username, password);
      const from = (location.state as { from?: string } | null)?.from;
      const destination = passwordChanged ? "/dashboard" : from || "/dashboard";
      navigate(destination, { replace: true });
    } catch (requestError) {
      setError(errorMessage(requestError));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="login-page">
      <section className="login-panel">
        <div className="brand login-brand">
          <span className="brand-mark">P</span>
          <span>
            People<span>Base</span>
          </span>
        </div>
        <div className="login-intro">
          <p className="eyebrow">Human resource management</p>
          <h1>Welcome back</h1>
          <p>
            Sign in to manage your people, structure, and access — all in one
            place.
          </p>
        </div>
        {passwordChanged && <Alert type="success">Password saved. Sign in with your new password.</Alert>}
        {error && <Alert>{error}</Alert>}
        <form onSubmit={handleSubmit} className="login-form">
          <label>
            <span>Username</span>
            <div className="input-with-icon">
              <Icon name="user" />
              <input
                autoFocus
                autoComplete="username"
                maxLength={100}
                value={username}
                onChange={(event) => setUsername(event.target.value)}
                placeholder="Enter your username"
                required
              />
            </div>
          </label>
          <label>
            <span>Password</span>
            <div className="input-with-icon">
              <Icon name="shield" />
              <input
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
                onClick={() => setShowPassword((value) => !value)}
              >
                {showPassword ? "Hide" : "Show"}
              </button>
            </div>
          </label>
          <button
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
                Sign in <Icon name="chevronRight" />
              </>
            )}
          </button>
        </form>
        <Link to="/forgot-password">Forgot your password?</Link>
        <p className="login-endpoint">
          <span /> API endpoint: {API_BASE_URL}
        </p>
      </section>
      <aside className="login-visual">
        <div className="visual-copy">
          <span className="visual-pill">
            <span /> People, organized.
          </span>
          <h2>A clear home for your growing team.</h2>
          <p>
            Keep employee records, departments, positions, and system access
            connected without the clutter.
          </p>
        </div>
        <div className="people-stack" aria-hidden="true">
          <div className="person-card person-one">
            <span className="person-avatar coral">
              <Icon name="user" />
            </span>
            <span>
              <strong>Employee records</strong>
              <small>Profiles and employment status</small>
            </span>
            <span className="online-dot" />
          </div>
          <div className="person-card person-two">
            <span className="person-avatar blue">
              <Icon name="building" />
            </span>
            <span>
              <strong>Organization</strong>
              <small>Departments and positions</small>
            </span>
            <span className="online-dot" />
          </div>
          <div className="person-card person-three">
            <span className="person-avatar green">
              <Icon name="shield" />
            </span>
            <span>
              <strong>Access control</strong>
              <small>Accounts and system roles</small>
            </span>
            <span className="online-dot" />
          </div>
          <div className="orbit orbit-one" />
          <div className="orbit orbit-two" />
        </div>
        <p className="visual-footer">
          PeopleBase <span>•</span> Foundation workspace
        </p>
      </aside>
    </div>
  );
}
