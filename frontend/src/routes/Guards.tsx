import type { PropsWithChildren } from "react";
import { Navigate, useLocation } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { canOpenRoute } from "./permissions";
import type { RouteWithPermission } from "./permissions";

import { LoadingState } from "../components/Common";

export function ProtectedRoute({ children }: PropsWithChildren) {
  const { isAuthenticated, isLoading } = useAuth();
  const location = useLocation();
  if (isLoading)
    return (
      <div className="app-loading">
        <span className="brand-mark">P</span>
        <LoadingState label="Restoring your session…" />
      </div>
    );
  if (!isAuthenticated)
    return <Navigate to="/login" state={{ from: location.pathname }} replace />;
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
