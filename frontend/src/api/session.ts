import type { LoginResponse } from "../types";

export const SESSION_KEY = "peoplebase.session";

function readStoredSession(): LoginResponse | null {
  try {
    const raw = localStorage.getItem(SESSION_KEY);
    if (!raw) return null;
    const session = JSON.parse(raw) as LoginResponse | null;
    return session?.account && typeof session.accessToken === "string" && session.accessToken &&
      Number.isFinite(Date.parse(session.expiresAt)) ? session : null;
  } catch {
    return null;
  }
}

export function readSession(): LoginResponse | null {
  const session = readStoredSession();
  return session && Date.parse(session.expiresAt) > Date.now() ? session : null;
}

export function saveSession(session: LoginResponse) {
  localStorage.setItem(SESSION_KEY, JSON.stringify(session));
}

export function removeSession(accessToken: string) {
  if (readStoredSession()?.accessToken !== accessToken) return false;
  localStorage.removeItem(SESSION_KEY);
  return true;
}
