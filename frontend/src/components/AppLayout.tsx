import { errorMessage } from "../api/client";
import { displayCode, roleLabel } from "../locale/labels";
import { vi } from "../locale/vi.ts";
import { useEffect, useRef, useState } from "react";
import { Link, NavLink, Outlet, useLocation } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { canOpenRoute } from "../routes/permissions";
import { developmentNavigationPreview, navigationHeading, visibleNavigation } from "../routes/navigation";
import type { NavigationGroup, NavigationItem } from "../routes/navigation";
import { Icon } from "./Icon";
import { initials } from "../utils/format";
import "./AppLayout.css";

function NavigationEntry({ item, close }: { item: NavigationItem; close: () => void }) {
  return <NavLink to={item.to} onClick={close} className={({ isActive }) => isActive ? "active" : ""}>
    <Icon name={item.icon} /><span>{item.label}</span>
  </NavLink>;
}

function NavigationBranch({ group, pathname, close }: { group: NavigationGroup; pathname: string; close: () => void }) {
  const [expanded, setExpanded] = useState(group.children.some((child) =>
    (pathname === child.to || pathname.startsWith(child.to + "/"))));
  return <details className="nav-group" open={expanded} onToggle={(event) => setExpanded(event.currentTarget.open)}>
    <summary><Icon name={group.icon} /><span>{group.label}</span><Icon className="nav-chevron" name="chevronRight" /></summary>
    <div className="nav-children">{group.children.map((item) => <NavigationEntry key={item.id} item={item} close={close} />)}</div>
  </details>;
}

export function AppLayout() {
  const { account, logout } = useAuth();
  const [signOutError, setSignOutError] = useState("");
  const [signingOut, setSigningOut] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);
  const accountMenu = useRef<HTMLDetailsElement>(null);
  const location = useLocation();
  const sections = visibleNavigation(account?.grants, account?.navigationContext);
  const { area, title } = navigationHeading(location.pathname, sections);
  const accountName = account?.fullName || account?.username;
  const roles = account?.roles.map(code => roleLabel(code)) ?? [];
  const accountLabel = account?.accountType === "SYSTEM_OWNER" ? vi.access.systemOwner
    : roles.length > 1 ? `${roles.length} vai trò`
    : roles[0] ?? displayCode(account?.managementLevel ?? "MEMBER");
  const close = () => setMenuOpen(false);
  useEffect(() => {
    if (!menuOpen) return;
    const first = document.querySelector<HTMLElement>(".sidebar a, .sidebar summary");
    first?.focus();
    return () => document.querySelector<HTMLButtonElement>(".mobile-menu")?.focus();
  }, [menuOpen]);
  useEffect(() => {
    const desktop = window.matchMedia("(min-width: 821px)");
    const resize = () => { if (desktop.matches) setMenuOpen(false); };
    desktop.addEventListener("change", resize);
    return () => desktop.removeEventListener("change", resize);
  }, []);
  useEffect(() => {
    accountMenu.current?.removeAttribute("open");
  }, [location.key]);
  useEffect(() => {
    function dismissOutside(event: PointerEvent) {
      const menu = accountMenu.current;
      if (menu?.open && event.target instanceof Node && !menu.contains(event.target)) menu.open = false;
    }
    document.addEventListener("pointerdown", dismissOutside);
    return () => document.removeEventListener("pointerdown", dismissOutside);
  }, []);

  async function signOut() {
    setSigningOut(true);
    setSignOutError("");
    try { await logout(); } catch (error) {
      setSignOutError(error instanceof Error ? errorMessage(error) : "Đăng xuất không thành công. Vui lòng thử lại.");
    } finally { setSigningOut(false); }
  }

  return <div className="app-shell" onKeyDown={(event) => {
    if (event.key === "Escape") close();
    if (!menuOpen || event.key !== "Tab") return;
    const controls = Array.from(document.querySelectorAll<HTMLElement>(".sidebar a, .sidebar summary, .sidebar-scrim"))
      .filter((element) => element.getClientRects().length > 0);
    const first = controls[0], last = controls.at(-1);
    if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last?.focus(); }
    else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first?.focus(); }
  }}>
    <aside id="workspace-sidebar" className={"sidebar" + (menuOpen ? " sidebar-open" : "")} aria-label="Thanh điều hướng">
      <div className="brand"><span className="brand-mark">P</span><span>People<span>Base</span></span></div>
      <nav className="main-nav" aria-label="Không gian làm việc">
        {sections.map((section) => <section className="nav-section" key={section.id} aria-labelledby={"nav-" + section.id}>
          <h2 className="nav-label" id={"nav-" + section.id}>{section.label}</h2>
          {section.items.map((item) => "children" in item
            ? <NavigationBranch key={item.id + ":" + location.pathname} group={item} pathname={location.pathname} close={close} />
            : <NavigationEntry key={item.id} item={item} close={close} />)}
        </section>)}
      </nav>
    </aside>
    {menuOpen && <button className="sidebar-scrim" onClick={close} aria-label="Đóng thanh điều hướng" />}
    <div className="app-main" inert={menuOpen || undefined}>
      <header className="topbar">
        <button className="icon-button mobile-menu" onClick={() => setMenuOpen(true)} aria-label="Mở thanh điều hướng"
          aria-expanded={menuOpen} aria-controls="workspace-sidebar"><Icon name="menu" /></button>
        <div className="topbar-title">
          {area && <span className="topbar-kicker" title={area}>{area}</span>}
          <strong title={title}>{title}</strong>
        </div>
        <div className="topbar-right">
          {developmentNavigationPreview && <span className="navigation-preview-label">Xem trước điều hướng</span>}
          <details ref={accountMenu} className="account-menu"
            onBlur={(event) => {
              if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) event.currentTarget.open = false;
            }}
            onKeyDown={(event) => {
              if (event.key !== "Escape" || !event.currentTarget.open) return;
              event.stopPropagation();
              event.currentTarget.open = false;
              event.currentTarget.querySelector("summary")?.focus();
            }}>
            <summary aria-label="Menu tài khoản">
              <span className="role-chip" title={accountLabel}>{accountLabel}</span>
              <span className="avatar">{initials(accountName)}</span>
            </summary>
            <div className="account-menu-panel">
              <div className="account-menu-identity">
                <strong>{accountName}</strong>
                <span>{roles.length > 1 ? roles.join(", ") : accountLabel}</span>
              </div>
              {canOpenRoute(account?.grants, "profile") && <Link to="/profile">{vi.access.myProfile}</Link>}
              <Link to="/change-password">{vi.access.changePassword}</Link>
              <button onClick={() => void signOut()} disabled={signingOut}><Icon name="logout" />{signingOut ? "Đang đăng xuất…" : "Đăng xuất"}</button>
            </div>
          </details>
        </div>
      </header>
      <main className="content">{signOutError && <p role="alert">{signOutError}</p>}<Outlet /></main>
    </div>
  </div>;
}
