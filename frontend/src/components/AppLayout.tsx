import { errorMessage } from "../api/client";
import { displayCode, roleLabel } from "../locale/labels";
import { vi } from "../locale/vi.ts";
import { useEffect, useRef, useState } from "react";
import { Link, NavLink, Outlet, matchPath, useLocation } from "react-router-dom";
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
    matchPath({ path: child.to, end: false }, pathname) !== null));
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
  const menuTrigger = useRef<HTMLButtonElement>(null);
  const drawerClose = useRef<HTMLButtonElement>(null);
  const accountMenu = useRef<HTMLDetailsElement>(null);
  const mainContent = useRef<HTMLElement>(null);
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
    const trigger = menuTrigger.current;
    drawerClose.current?.focus();
    return () => {
      if (trigger?.getClientRects().length) trigger.focus();
    };
  }, [menuOpen]);
  useEffect(() => {
    const mobile = window.matchMedia("(max-width: 820px)");
    const resize = () => { if (!mobile.matches) setMenuOpen(false); };
    mobile.addEventListener("change", resize);
    return () => mobile.removeEventListener("change", resize);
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

  return <div className="app-shell">
    <a href="#main-content" className="skip-link" inert={menuOpen || undefined} onClick={(event) => {
      event.preventDefault();
      mainContent.current?.focus();
    }}>Đến nội dung chính</a>
    <div id="workspace-sidebar" className={"sidebar" + (menuOpen ? " sidebar-open" : "")} aria-label="Thanh điều hướng"
      role={menuOpen ? "dialog" : "complementary"} aria-modal={menuOpen || undefined} onKeyDown={(event) => {
        if (!menuOpen) return;
        if (event.key === "Escape") {
          event.stopPropagation();
          close();
        }
        if (event.key !== "Tab") return;
        const controls = event.currentTarget.querySelectorAll<HTMLElement>(
          ".sidebar-close, .nav-section > a[href], .nav-group > summary, .nav-group[open] a[href]",
        );
        const first = controls[0], last = controls[controls.length - 1];
        if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last?.focus(); }
        else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first?.focus(); }
      }}>
      <div className="sidebar-heading">
        <div className="brand"><span className="brand-mark">P</span><span>People<span>Base</span></span></div>
        {menuOpen && <button ref={drawerClose} type="button" className="icon-button sidebar-close"
          aria-label="Đóng thanh điều hướng" onClick={close}><Icon name="close" /></button>}
      </div>
      <nav className="main-nav" aria-label="Không gian làm việc">
        {sections.map((section) => <section className="nav-section" key={section.id} aria-labelledby={"nav-" + section.id}>
          <h2 className="nav-label" id={"nav-" + section.id}>{section.label}</h2>
          {section.items.map((item) => "children" in item
            ? <NavigationBranch key={item.id + ":" + location.pathname} group={item} pathname={location.pathname} close={close} />
            : <NavigationEntry key={item.id} item={item} close={close} />)}
        </section>)}
      </nav>
    </div>
    {menuOpen && <div className="sidebar-scrim" onClick={close} aria-hidden="true" />}
    <div className="app-main" inert={menuOpen || undefined}>
      <header className="topbar">
        <button ref={menuTrigger} type="button" className="icon-button mobile-menu" onClick={() => setMenuOpen(true)} aria-label="Mở thanh điều hướng"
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
      <main ref={mainContent} id="main-content" className="content" tabIndex={-1}>
        {signOutError && <p role="alert">{signOutError}</p>}<Outlet />
      </main>
    </div>
  </div>;
}
