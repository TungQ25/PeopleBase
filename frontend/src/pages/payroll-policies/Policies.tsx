import { useState } from "react";
import { PayPolicies, BasisPolicies } from "./Versions";
import { PageHeader } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { Plans } from "./Plans";
import { WorkCreditPolicies } from "./WorkCreditPolicies";
import { AllowancePolicies } from "./AllowancePolicies";
import { Assignments } from "./Assignments";
import { nonSelfScopes, organizationScope } from "../../routes/permissions";
import { Catalog } from "./Catalog";
import { PolicyOverview } from "./PolicyOverview";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "./policies.css";
export default function Policies() {
  const { account } = useAuth();
  return (
    <Workspace
      key={JSON.stringify([
        account?.accountId,
        account?.employeeId,
        account?.grants,
      ])}
    />
  );
}
function Workspace() {
  const { can } = useAuth();
  const catalog = can("payroll.manage_pay_component", organizationScope);
  const policy = can("payroll.view", organizationScope);
  const compensation = can("payroll.view_compensation", nonSelfScopes);
  const previewAllowance = compensation && can("payroll.view", nonSelfScopes);
  const tabs = [
    "Tổng quan",
    ...(catalog ? ["Khoản trả"] : []),
    ...(compensation ? ["Mức hưởng"] : []),
    ...(can("payroll.view_plan_assignment", nonSelfScopes) ? ["Phân bổ"] : []),
    ...(policy ? ["Quy đổi công"] : []),
    ...(policy || compensation ? ["Phụ cấp"] : []),
    ...(policy || previewAllowance ? ["Căn cứ OT"] : []),
    ...(policy ? ["Chính sách lương"] : []),
  ];
  const [tab, select] = useState(tabs[0]);
  const [selected, open] = useState<string>();

  return (
    <div className="page am pp">
      <PageHeader
        title="Chính sách lương và phúc lợi"
        description={tab === "Khoản trả" ? selected ? "Chi tiết khoản trả · " + selected
          : "Tra cứu danh mục thu nhập và khấu trừ."
          : tab === "Mức hưởng" ? "Tra cứu mức lương, phụ cấp và các khoảng hiệu lực theo nhân viên."
          : tab === "Phụ cấp" ? "Căn cứ tính, điều kiện hưởng và mức phụ cấp theo hiệu lực."
            : "Tra cứu cấu hình, mức hưởng và thời gian áp dụng."}
      />
      <nav className="page-tabs" aria-label="Cấu hình lương">
        {tabs.map((t) => (
          <button
            key={t}
            type="button"
            aria-current={tab === t ? "page" : undefined}
            onClick={() => {
              open(undefined);
              select(t);
            }}
          >
            {t}
          </button>
        ))}
      </nav>
      {tab === "Tổng quan" && <PolicyOverview catalog={catalog} policy={policy} compensation={compensation} />}
      {tab === "Quy đổi công" && <WorkCreditPolicies />}
      {tab === "Phụ cấp" && <AllowancePolicies canPreview={previewAllowance} pickPeriod={policy} />}
      {tab === "Phân bổ" && <Plans />}
      {tab === "Mức hưởng" && <Assignments />}
      {tab === "Căn cứ OT" && <BasisPolicies />}
      {tab === "Chính sách lương" && <PayPolicies />}
      {tab === "Khoản trả" && catalog && <Catalog selected={selected} select={open} />}
    </div>
  );
}
