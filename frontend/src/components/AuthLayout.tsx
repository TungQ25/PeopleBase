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
import activateOrganizationTile from "../assets/account-security/activate-organization-tile.svg";
import activateOrganizationIcon from "../assets/account-security/activate-organization-icon.svg";
import activateOrganizationDot from "../assets/account-security/activate-organization-dot.svg";
import activateAccessTile from "../assets/account-security/activate-access-tile.svg";
import activateAccessDot from "../assets/account-security/activate-access-dot.svg";
import requestOrganizationTile from "../assets/account-security/request-organization-tile.svg";
import requestAccessTile from "../assets/account-security/request-access-tile.svg";
import resetEmployeeTile from "../assets/account-security/reset-employee-tile.svg";
import resetEmployeeIcon from "../assets/account-security/reset-employee-icon.svg";
import resetEmployeeDot from "../assets/account-security/reset-employee-dot.svg";
import resetOrganizationTile from "../assets/account-security/reset-organization-tile.svg";
import resetOrganizationIcon from "../assets/account-security/reset-organization-icon.svg";
import resetOrganizationDot from "../assets/account-security/reset-organization-dot.svg";
import resetAccessTile from "../assets/account-security/reset-access-tile.svg";
import resetAccessIcon from "../assets/account-security/reset-access-icon.svg";
import resetAccessDot from "../assets/account-security/reset-access-dot.svg";

const signInAssets = { promiseDot, orbitOuter, orbitInner, employeeTile, employeeIcon, employeeDot, organizationTile, organizationIcon, organizationDot, accessTile, accessIcon, accessDot };
const visualAssets = {
  signin: signInAssets,
  activate: { ...signInAssets, organizationTile: activateOrganizationTile, organizationIcon: activateOrganizationIcon, organizationDot: activateOrganizationDot, accessTile: activateAccessTile, accessDot: activateAccessDot },
  request: { ...signInAssets, organizationTile: requestOrganizationTile, organizationIcon: activateOrganizationIcon, organizationDot: activateOrganizationDot, accessTile: requestAccessTile, accessDot: activateAccessDot },
  reset: { ...signInAssets, employeeTile: resetEmployeeTile, employeeIcon: resetEmployeeIcon, employeeDot: resetEmployeeDot, organizationTile: resetOrganizationTile, organizationIcon: resetOrganizationIcon, organizationDot: resetOrganizationDot, accessTile: resetAccessTile, accessIcon: resetAccessIcon, accessDot: resetAccessDot },
};

export function AuthActionArrow() {
  return <span className="login-arrow" aria-hidden="true"><img className="arrow-line" src={arrowLine} alt="" /><img className="arrow-head" src={arrowHead} alt="" /></span>;
}

export function AuthLayout({ mode = "signin", children }: PropsWithChildren<{ mode?: "signin" | "activate" | "request" | "reset" }>) {
  const assets = visualAssets[mode];
  const Root = mode === "signin" ? "div" : "main";
  return (
    <Root className={"login-page auth01-login" + (mode === "signin" ? "" : " auth02-security auth02-" + mode)}>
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
            <img src={assets.promiseDot} alt="" aria-hidden="true" /> People, organized.
          </span>
          <h2>A clear home for your growing team.</h2>
          <p>
            Keep employee records, departments, positions, and system access
            connected without the clutter.
          </p>
        </div>
        <div className="people-stack" aria-hidden="true">
          <div className="person-card person-one">
            <span className="person-avatar"><img className="tile-background" src={assets.employeeTile} alt="" /><img className="feature-icon" src={assets.employeeIcon} alt="" /></span>
            <span>
              <strong>Employee records</strong>
              <small>Profiles and employment status</small>
            </span>
            <img className="online-dot" src={assets.employeeDot} alt="" />
          </div>
          <div className="person-card person-two">
            <span className="person-avatar"><img className="tile-background" src={assets.organizationTile} alt="" /><img className="feature-icon" src={assets.organizationIcon} alt="" /></span>
            <span>
              <strong>Organization</strong>
              <small>Departments and positions</small>
            </span>
            <img className="online-dot" src={assets.organizationDot} alt="" />
          </div>
          <div className="person-card person-three">
            <span className="person-avatar"><img className="tile-background" src={assets.accessTile} alt="" /><img className="feature-icon" src={assets.accessIcon} alt="" /></span>
            <span>
              <strong>Access control</strong>
              <small>Accounts and system roles</small>
            </span>
            <img className="online-dot" src={assets.accessDot} alt="" />
          </div>
          <img className="orbit orbit-one" src={assets.orbitOuter} alt="" />
          <img className="orbit orbit-two" src={assets.orbitInner} alt="" />
        </div>
        <p className="visual-footer">
          PeopleBase <span>•</span> Foundation workspace
        </p>
      </aside>
    </Root>
  );
}
