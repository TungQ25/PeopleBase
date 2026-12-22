import { useState } from "react";
import { NavLink, Outlet, useLocation } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { canOpenRoute } from "../routes/permissions";
import type { RouteWithPermission } from "../routes/permissions";
import { Icon } from "./Icon";
import type { IconName } from "./Icon";
import { initials, titleCase } from "../utils/format";


interface NavItem {
  to: string;
  label: string;
  icon: IconName;
  route?: RouteWithPermission;
}

const navigation: NavItem[] = [
  { to: "/dashboard", label: "Overview", icon: "dashboard" },
  {
    to: "/employees",
    label: "Employees",
    icon: "employees",
    route: "employees",
  },
  { to: "/departments", label: "Departments", icon: "departments", route: "departments" },
  { to: "/positions", label: "Positions", icon: "positions", route: "positions" },
  { to: "/accounts", label: "Accounts", icon: "accounts", route: "accounts" },
  { to: "/access", label: "Roles & permissions", icon: "shield", route: "access" },
  { to: "/profile", label: "My profile", icon: "profile" },
];

export function AppLayout() {
  const { account, logout } = useAuth();
  const [signOutError, setSignOutError] = useState("");
  const [menuOpen, setMenuOpen] = useState(false);
  const location = useLocation();
  const items = navigation.filter(
    (item) => !item.route || canOpenRoute(account?.grants, item.route),
  );
  const pageTitle =
    location.pathname === "/change-password" ? "Change Password" : [...navigation]
      .sort((a, b) => b.to.length - a.to.length)
      .find((item) => location.pathname.startsWith(item.to))?.label ??
    "PeopleBase";

  return (
    <div className="app-shell">
      <aside className={`sidebar ${menuOpen ? "sidebar-open" : ""}`}>
        <div className="brand">
          <span className="brand-mark">P</span>
          <span>
            People<span>Base</span>
          </span>
        </div>
        <p className="nav-label">Workspace</p>
        <nav className="main-nav" aria-label="Workspace">
          {items.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              onClick={() => setMenuOpen(false)}
              className={({ isActive }) => (isActive ? "active" : "")}
            >
              <Icon name={item.icon} />
              <span>{item.label}</span>
            </NavLink>
          ))}
        </nav>
        <div className="sidebar-spacer" />
        <div className="sidebar-help">
          <span className="sidebar-help-icon">
            <Icon name="shield" />
          </span>
          <strong>Secure workspace</strong>
          <p>Access is based on your effective permissions.</p>
        </div>
        <button className="sidebar-profile" onClick={() => void logout().catch(() => setSignOutError("Could not revoke your session. Please retry."))} title="Sign out">
          <span className="avatar avatar-small">
            {initials(account?.fullName || account?.username)}
          </span>
          <span className="sidebar-user">
            <strong>{account?.fullName || account?.username}</strong>
            <small>{account?.accountType && titleCase(account.accountType)}</small>
          </span>
          <Icon name="logout" />
        </button>
      </aside>
      {menuOpen && (
        <button
          className="sidebar-scrim"
          onClick={() => setMenuOpen(false)}
          aria-label="Close navigation"
        />
      )}
      <div className="app-main">
        <header className="topbar">
          <button
            className="icon-button mobile-menu"
            onClick={() => setMenuOpen(true)}
            aria-label="Open navigation"
          >
            <Icon name="menu" />
          </button>
          <div className="topbar-title">
            <span className="topbar-kicker">People operations</span>
            <strong>{pageTitle}</strong>
          </div>
          <div className="topbar-right">
            <span className="role-chip">
              {account?.accountType && titleCase(account.accountType)}
            </span>
            <span className="avatar">
              {initials(account?.fullName || account?.username)}
            </span>
          </div>
        </header>
        <main className="content">
          {signOutError && <p role="alert">{signOutError}</p>}
          <Outlet />
        </main>
      </div>
    </div>
  );
}
