/* eslint-disable react-refresh/only-export-components */
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from "react";
import type { PropsWithChildren } from "react";
import { authApi } from "../api/peoplebase";
import { ApiRequestError, setUnauthorizedHandler } from "../api/client";
import { readSession, removeSession, saveSession, SESSION_KEY } from "../api/session";
import { hasGrant } from "../routes/permissions";
import type { Account, DataScope, LoginResponse } from "../types";

interface AuthContextValue {
  account: Account | null;
  isAuthenticated: boolean;
  isLoading: boolean;
  passwordChanged: boolean;
  sessionError: string;
  retrySession: () => Promise<void>;
  login: (username: string, password: string) => Promise<Account>;
  logout: () => Promise<void>;
  changePassword: (currentPassword: string, password: string) => Promise<void>;
  can: (permission: string, scopes?: readonly DataScope[]) => boolean;
  refreshAccount: () => Promise<Account | null>;
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

export function AuthProvider({ children }: PropsWithChildren) {
  const [session, setSession] = useState<LoginResponse | null>(readSession);
  const [isLoading, setIsLoading] = useState(() => Boolean(readSession()));
  const [passwordChanged, setPasswordChanged] = useState(false);
  const refreshSequence = useRef(0);
  const authSequence = useRef(0);
  const verificationSequence = useRef(0);
  const [sessionError, setSessionError] = useState("");

  const clearSession = useCallback((accessToken: string) => {
    if (removeSession(accessToken)) {
      ++authSequence.current;
      ++refreshSequence.current;
      setSessionError("");
    }
    const activeSession = readSession();
    setSession((current) => current?.accessToken === accessToken ? activeSession : current);
  }, []);

  const logout = useCallback(async () => {
    const saved = readSession();
    if (!saved) return;
    ++authSequence.current;
    try {
      await authApi.logout(saved.accessToken);
    } catch (error) {
      if (readSession()?.accessToken !== saved.accessToken) return;
      throw error;
    }
    clearSession(saved.accessToken);
  }, [clearSession]);

  const changePassword = useCallback(async (currentPassword: string, password: string) => {
    const saved = readSession();
    if (!saved) throw new ApiRequestError(401);
    await authApi.changePassword(saved.accessToken, currentPassword, password);
    clearSession(saved.accessToken);
    if (!readSession()) setPasswordChanged(true);
  }, [clearSession]);

  const refreshAccount = useCallback(async () => {
    const saved = readSession();
    if (!saved) return null;
    const sequence = ++refreshSequence.current;
    const account = await authApi.me(saved.accessToken);
    if (sequence !== refreshSequence.current || readSession()?.accessToken !== saved.accessToken) return null;
    const next = { ...saved, account };
    saveSession(next);
    setSession(next);
    setSessionError("");
    return account;
  }, []);

  const retrySession = useCallback(async () => {
    const saved = readSession();
    const sequence = ++verificationSequence.current;
    setIsLoading(true);
    try {
      await refreshAccount();
    } catch {
      if (sequence === verificationSequence.current && saved && readSession()?.accessToken === saved.accessToken)
        setSessionError("Không thể xác minh phiên đăng nhập. Hãy kiểm tra kết nối và thử lại.");
    } finally {
      if (sequence === verificationSequence.current) setIsLoading(false);
    }
  }, [refreshAccount]);

  useEffect(() => {
    setUnauthorizedHandler(clearSession);
    return () => setUnauthorizedHandler(undefined);
  }, [clearSession]);

  useEffect(() => {
    const saved = readSession();
    const sequence = ++verificationSequence.current;
    let active = true;
    refreshAccount()
      .catch(() => {
        if (active && sequence === verificationSequence.current && saved && readSession()?.accessToken === saved.accessToken)
          setSessionError("Không thể xác minh phiên đăng nhập. Hãy kiểm tra kết nối và thử lại.");
      })
      .finally(() => {
        if (active && sequence === verificationSequence.current) setIsLoading(false);
      });
    return () => {
      active = false;
    };
  }, [refreshAccount]);

  const login = useCallback(async (username: string, password: string) => {
    const sequence = ++authSequence.current;
    const previousToken = readSession()?.accessToken;
    const response = await authApi.login(username, password);
    if (sequence !== authSequence.current || readSession()?.accessToken !== previousToken)
      throw new ApiRequestError(409, { message: "Phiên đăng nhập đã thay đổi. Vui lòng đăng nhập lại." });
    const expiry = Date.parse(response.expiresAt);
    if (!response.accessToken || response.tokenType !== "Bearer" || !response.account ||
        !Number.isFinite(expiry) || expiry <= Date.now()) throw new ApiRequestError(401);
    ++refreshSequence.current;
    saveSession(response);
    setSession(response);
    setPasswordChanged(false);
    setSessionError("");
    return response.account;
  }, []);

  const can = useCallback((permission: string, scopes?: readonly DataScope[]) =>
    hasGrant(session?.account.grants, permission, scopes), [session]);

  useEffect(() => {
    const syncSession = (event: StorageEvent) => {
      if (event.storageArea === localStorage && (event.key === SESSION_KEY || event.key === null)) {
        ++authSequence.current;
        ++refreshSequence.current;
        setSessionError("");
        const next = readSession();
        setSession(next);
        if (next) {
          void retrySession();
        } else {
          ++verificationSequence.current;
          setIsLoading(false);
        }
      }
    };
    window.addEventListener("storage", syncSession);
    return () => window.removeEventListener("storage", syncSession);
  }, [retrySession]);

  const accessToken = session?.accessToken;
  const expiresAt = session?.expiresAt;
  useEffect(() => {
    if (!accessToken || !expiresAt) return;
    const expiry = Date.parse(expiresAt);
    const scheduleExpiry = () => {
      const remaining = expiry - Date.now();
      if (remaining <= 0) clearSession(accessToken);
      else expiryTimer = window.setTimeout(scheduleExpiry, Math.min(remaining, 2_147_483_647));
    };
    let expiryTimer = window.setTimeout(scheduleExpiry, Math.min(expiry - Date.now(), 2_147_483_647));
    const refresh = () => {
      if (Date.now() >= expiry) clearSession(accessToken);
      else void refreshAccount().catch(() => undefined);
    };
    window.addEventListener("focus", refresh);
    const timer = window.setInterval(refresh, 60_000);
    return () => {
      window.removeEventListener("focus", refresh);
      window.clearInterval(timer);
      window.clearTimeout(expiryTimer);
    };
  }, [accessToken, expiresAt, clearSession, refreshAccount]);

  const value = useMemo<AuthContextValue>(
    () => ({
      account: session?.account ?? null,
      isAuthenticated: Boolean(session?.accessToken) && !sessionError,
      isLoading,
      passwordChanged,
      sessionError,
      retrySession,
      login,
      logout,
      changePassword,
      can,
      refreshAccount,
    }),
    [isLoading, passwordChanged, sessionError, retrySession, login, logout, changePassword, can, refreshAccount, session],
  );

  return <AuthContext.Provider key={session?.account.accountId} value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) throw new Error("useAuth must be used inside AuthProvider");
  return context;
}
