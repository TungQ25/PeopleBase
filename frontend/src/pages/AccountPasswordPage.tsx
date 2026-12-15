import { vi } from "../locale/vi.ts";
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
  activate: { title: vi.access.activateYourAccount, introduction: "Đặt mật khẩu bằng liên kết kích hoạt đã gửi đến email cá nhân của bạn.", action: vi.access.activateYourAccount },
  request: { title: "Bạn quên mật khẩu?", introduction: "Nhập tên đăng nhập để yêu cầu hướng dẫn đặt lại mật khẩu.", action: "Gửi liên kết đặt lại mật khẩu" },
  reset: { title: "Đặt lại mật khẩu", introduction: "Dùng liên kết đặt lại mật khẩu để tạo mật khẩu mới.", action: "Đặt lại mật khẩu" },
  change: { title: vi.access.changePassword, introduction: "Cập nhật mật khẩu cho tài khoản đang đăng nhập.", action: vi.access.changePassword },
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
        aria-label={`${visible ? "Ẩn" : "Hiện"} ${label.toLowerCase()}`} aria-pressed={visible} aria-controls={id}
        onClick={() => setVisible((value) => !value)}>{visible ? "Ẩn" : "Hiện"}</button>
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
  const savedMessage = "Đã lưu mật khẩu. Hãy đăng nhập bằng mật khẩu mới.";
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
      setError("Mật khẩu xác nhận không khớp.");
      return;
    }
    if (mode !== "request" && /^[\p{White_Space}\uFEFF]*$/u.test(password)) {
      setError("Mật khẩu mới không được chỉ chứa khoảng trắng.");
      return;
    }
    if (mode !== "request" && Array.from(password).length < 6) {
      setError("Mật khẩu mới phải có ít nhất 6 ký tự.");
      return;
    }
    if (mode !== "request" && new TextEncoder().encode(password).length > 72) {
      setError("Mật khẩu mới không được vượt quá 72 byte UTF-8.");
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
        ? "Nếu tài khoản đủ điều kiện, hướng dẫn đặt lại mật khẩu sẽ được gửi đến email cá nhân của chủ tài khoản."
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
        ? "Không thể kết nối. Hãy kiểm tra kết nối và thử lại."
        : failure instanceof ApiRequestError && failure.status >= 500
          ? "Dịch vụ bảo mật tài khoản tạm thời không khả dụng. Vui lòng thử lại."
          : errorMessage(failure));
      if (failure instanceof ApiRequestError && failure.status < 500) setFieldErrors(failure.fieldMessages);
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
      {missing && !displayedNotice && <Alert>Liên kết bị thiếu hoặc không hợp lệ. Hãy mở liên kết đầy đủ trong email.</Alert>}
  </>;
  const passwordForm = !displayedNotice && !missing && (
        <form className={mode === "change" ? "panel security-form security-change-form" : "login-form"}
          onSubmit={submit} aria-busy={saving} aria-describedby={error ? "account-password-error" : undefined}>
          {mode === "change" && <h2>Bảo mật tài khoản</h2>}
          <div className="security-credentials">
          {mode === "request" ? (
            <div>
              <label htmlFor="reset-username">{vi.access.username}</label>
              <div className="input-with-icon">
                <img src={userInput} alt="" aria-hidden="true" />
                <input id="reset-username" name="username" placeholder="Nhập tên đăng nhập" autoComplete="username"
                  maxLength={100} disabled={saving} aria-invalid={Boolean(fieldErrors.username)}
                  aria-describedby={`reset-privacy${fieldErrors.username ? " reset-username-error" : ""}`} required autoFocus />
              </div>
              {fieldErrors.username && <p id="reset-username-error" className="field-error">{fieldErrors.username}</p>}
            </div>
          ) : (
            <>
              {mode === "change" && <PasswordField mode={mode} name="current" label="Mật khẩu hiện tại"
                placeholder="Nhập mật khẩu hiện tại" disabled={saving} error={fieldErrors.currentPassword} first />}
              <PasswordField mode={mode} name="password" label="Mật khẩu mới" placeholder="Nhập mật khẩu mới"
                disabled={saving} error={fieldErrors.password} first={mode !== "change"} />
              <PasswordField mode={mode} name="confirmation" label="Xác nhận mật khẩu" placeholder="Nhập lại mật khẩu mới"
                disabled={saving} />
            </>
          )}
          </div>
          {mode === "request"
            ? <p id="reset-privacy" className="security-guidance">Hệ thống sẽ gửi hướng dẫn nếu tìm thấy tài khoản đủ điều kiện.</p>
            : <p id={`${mode}-password-guidance`} className="security-guidance">Dùng ít nhất 6 ký tự và tối đa 72 byte UTF-8. Mật khẩu không được chỉ chứa khoảng trắng.</p>}
          <div className={mode === "change" ? "security-actions" : undefined}>
            {mode === "change" && <button type="button" className="button button-secondary" disabled={saving}
              onClick={() => navigate("/profile")}>{vi.common.cancel}</button>}
            <button type="submit" className={"button button-primary" + (mode !== "change" ? " button-block" : "")} disabled={saving}>
              {saving ? <><span className="spinner spinner-light" />{vi.common.sending}</> : <>{copy[mode].action}{mode !== "change" && <AuthActionArrow />}</>}
            </button>
          </div>
        </form>
  );

  if (mode === "change") return <div className="page account-security-page">
    <p className="security-breadcrumb">Tài khoản / Đổi mật khẩu</p>
    <PageHeader title={copy.change.title} description={copy.change.introduction} />
    {feedback}{passwordForm}
  </div>;

  return <AuthLayout mode={mode}>
    <div className="login-intro">
      <p className="eyebrow">Quản lý nhân sự</p>
      <h1>{copy[mode].title}</h1>
      <p>{copy[mode].introduction}</p>
    </div>
    {feedback}{passwordForm}
    <Link to="/login" className="security-return">Quay lại đăng nhập</Link>
  </AuthLayout>;
}
