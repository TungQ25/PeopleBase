import type { PropsWithChildren } from "react";
import { Navigate, useLocation } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { canOpenRoute } from "./permissions";
import type { RouteWithPermission } from "./permissions";
import { navigationItems, navigationState } from "./navigation";

import { Alert, LoadingState } from "../components/Common";

export function ProtectedRoute({ children }: PropsWithChildren) {
  const { isAuthenticated, isLoading, sessionError, retrySession } = useAuth();
  const location = useLocation();
  if (isLoading)
    return (
      <div className="app-loading">
        <span className="brand-mark">P</span>
        <LoadingState label="Đang khôi phục phiên đăng nhập…" />
      </div>
    );
  if (sessionError)
    return <div className="app-loading"><Alert>{sessionError}</Alert>
      <button className="button button-primary" onClick={() => void retrySession()}>Thử xác minh lại phiên đăng nhập</button></div>;
  if (!isAuthenticated)
    return <Navigate to="/login" state={{ from: location.pathname + location.search + location.hash }} replace />;
  return children;
}

export function PermissionRoute({
  route,
  children,
}: PropsWithChildren<{ route: RouteWithPermission }>) {
  const { account } = useAuth();
  if (!canOpenRoute(account?.grants, route)) return <Navigate to="/dashboard" replace />;
  return children;
}

/** Module boundaries use the same availability and permission decision as the Sidebar. */
export function NavigationRoute({ id, permission, children }: PropsWithChildren<{ id: string; permission?: RouteWithPermission }>) {
  const { account } = useAuth();
  const item = navigationItems.find((entry) => entry.id === id);
  if (!item || navigationState(account?.grants, item, permission, account?.navigationContext) !== "enabled") return <Navigate to="/dashboard" replace />;
  return children;
}
