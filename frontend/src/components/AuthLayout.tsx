import { vi } from "../locale/vi.ts";
import type { PropsWithChildren } from "react";
import "../pages/LoginPage.css";
import promiseDot from "../assets/login/promise-dot.svg";
import orbitOuter from "../assets/login/orbit-outer.svg";
import orbitInner from "../assets/login/orbit-inner.svg";
import employeeTile from "../assets/login/employee-tile.svg";
import employeeIcon from "../assets/login/employee-icon.svg";
import employeeDot from "../assets/login/employee-dot.svg";
import organizationTile from "../assets/login/organization-tile.svg";
import organizationIcon from "../assets/login/organization-icon.svg";
import organizationDot from "../assets/login/organization-dot.svg";
import accessTile from "../assets/login/access-tile.svg";
import accessIcon from "../assets/login/access-icon.svg";
import accessDot from "../assets/login/access-dot.svg";
import arrowLine from "../assets/login/arrow-line.svg";
import arrowHead from "../assets/login/arrow-head.svg";

const signInAssets = { promiseDot, orbitOuter, orbitInner, employeeTile, employeeIcon, employeeDot, organizationTile, organizationIcon, organizationDot, accessTile, accessIcon, accessDot };

export function AuthActionArrow() {
  return <span className="login-arrow" aria-hidden="true"><img className="arrow-line" src={arrowLine} alt="" /><img className="arrow-head" src={arrowHead} alt="" /></span>;
}

export function AuthLayout({ mode = "signin", children }: PropsWithChildren<{ mode?: "signin" | "activate" | "request" | "reset" }>) {
  const assets = signInAssets;
  const Root = mode === "signin" ? "div" : "main";
  return (
    <Root className="login-page auth01-login">
      <section className="login-panel">
        <div className="brand login-brand">
          <span className="brand-mark">P</span>
          <span>
            People<span>Base</span>
          </span>
        </div>
        <div className="login-content">{children}</div>
      </section>
      <aside className="login-visual">
        <div className="visual-copy">
          <span className="visual-pill">
            <img src={assets.promiseDot} alt="" aria-hidden="true" /> Quản lý nhân sự dễ dàng
          </span>
          <h2>Đồng hành cùng đội ngũ của bạn.</h2>
          <p>
            Quản lý hồ sơ nhân viên, phòng ban, chức danh và quyền truy cập trên cùng một hệ thống.
          </p>
        </div>
        <div className="people-stack" aria-hidden="true">
          <div className="person-card person-one">
            <span className="person-avatar"><img className="tile-background" src={assets.employeeTile} alt="" /><img className="feature-icon" src={assets.employeeIcon} alt="" /></span>
            <span>
              <strong>{vi.people.employeeProfile}</strong>
              <small>Hồ sơ và tình trạng làm việc</small>
            </span>
            <img className="online-dot" src={assets.employeeDot} alt="" />
          </div>
          <div className="person-card person-two">
            <span className="person-avatar"><img className="tile-background" src={assets.organizationTile} alt="" /><img className="feature-icon" src={assets.organizationIcon} alt="" /></span>
            <span>
              <strong>{vi.people.organization}</strong>
              <small>Phòng ban và chức danh</small>
            </span>
            <img className="online-dot" src={assets.organizationDot} alt="" />
          </div>
          <div className="person-card person-three">
            <span className="person-avatar"><img className="tile-background" src={assets.accessTile} alt="" /><img className="feature-icon" src={assets.accessIcon} alt="" /></span>
            <span>
              <strong>Quản lý truy cập</strong>
              <small>Tài khoản và vai trò</small>
            </span>
            <img className="online-dot" src={assets.accessDot} alt="" />
          </div>
          <img className="orbit orbit-one" src={assets.orbitOuter} alt="" />
          <img className="orbit orbit-two" src={assets.orbitInner} alt="" />
        </div>
        <p className="visual-footer">
          PeopleBase <span>•</span> Không gian làm việc
        </p>
      </aside>
    </Root>
  );
}
