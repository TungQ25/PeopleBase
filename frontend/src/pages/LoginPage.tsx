import { vi } from "../locale/vi.ts";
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
  if (isLoading) return <div className="app-loading"><LoadingState label="Đang khôi phục phiên đăng nhập…" /></div>;
  if (isAuthenticated) return <Navigate to={passwordChanged ? "/dashboard" : postLoginPath(from, account?.grants, account?.navigationContext)} replace />;

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    if (submittingRef.current) return;
    if (!username.trim()) { setError("Vui lòng nhập tên đăng nhập."); return; }
    submittingRef.current = true;
    setSubmitting(true);
    setFieldErrors({});
    setError("");
    try {
      const account = await login(username.trim(), password);
      navigate(passwordChanged ? "/dashboard" : postLoginPath(from, account.grants, account.navigationContext), { replace: true });
    } catch (requestError) {
      setError(requestError instanceof ApiRequestError && requestError.status === 0
        ? "Không thể kết nối. Hãy kiểm tra kết nối và thử lại."
        : requestError instanceof ApiRequestError && requestError.status >= 500
          ? "Tạm thời không thể đăng nhập. Vui lòng thử lại."
          : errorMessage(requestError));
      if (requestError instanceof ApiRequestError) setFieldErrors(requestError.fieldMessages);
    } finally {
      submittingRef.current = false;
      setSubmitting(false);
    }
  }

  return (
    <AuthLayout>
          <div className="login-intro">
            <p className="eyebrow">Quản lý nhân sự</p>
            <h1>Chào mừng bạn trở lại</h1>
            <p>
              Đăng nhập để quản lý nhân viên, cơ cấu tổ chức và quyền truy cập.
            </p>
          </div>
          {passwordChanged && <Alert type="success">Đã lưu mật khẩu. Hãy đăng nhập bằng mật khẩu mới.</Alert>}
          {sessionError && <Alert>{sessionError}</Alert>}
          {error && <div id="login-error"><Alert>{error}</Alert></div>}
          <form onSubmit={handleSubmit} className="login-form" aria-busy={submitting}>
            <div>
              <label htmlFor="login-username">{vi.access.username}</label>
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
                  placeholder="Nhập tên đăng nhập"
                  required
                />
              </div>
              {fieldErrors.username && <p className="field-error">{fieldErrors.username}</p>}
            </div>
            <div>
              <label htmlFor="login-password">Mật khẩu</label>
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
                  placeholder="Nhập mật khẩu"
                  required
                />
                <button
                  type="button"
                  className="text-button password-toggle"
                  aria-label={showPassword ? "Ẩn mật khẩu" : "Hiện mật khẩu"}
                  aria-pressed={showPassword}
                  aria-controls="login-password"
                  onClick={() => setShowPassword((value) => !value)}
                >
                  {showPassword ? "Ẩn" : "Hiện"}
                </button>
              </div>
              {fieldErrors.password && <p className="field-error">{fieldErrors.password}</p>}
            </div>
            <div className="login-recovery"><Link to="/forgot-password">Quên mật khẩu?</Link></div>
            <button
              type="submit"
              className="button button-primary button-block"
              disabled={submitting}
            >
              {submitting ? (
                <>
                  <span className="spinner spinner-light" />
                  Đang đăng nhập…
                </>
              ) : (
                <>
                  Đăng nhập <AuthActionArrow />
                </>
              )}
            </button>
          </form>
    </AuthLayout>
  );
}
