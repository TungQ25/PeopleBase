import { useState } from "react";
import { PayPolicies, BasisPolicies } from "./Versions";
import { PageHeader } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { Plans } from "./Plans";
import { Work } from "./Settings";
import { Assignments } from "./Assignments";
import { nonSelfScopes, organizationScope } from "../../routes/permissions";
import { useData } from "../my-attendance/data";
import { root, names, methods } from "./model";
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
  const tabs = [
    ...(can("payroll.view", organizationScope)
      ? ["Quy đổi công", "Căn cứ OT", "Chính sách lương"]
      : []),
    ...(can("payroll.view_plan_assignment", nonSelfScopes) ? ["Phân bổ"] : []),
    ...(can("payroll.view_compensation", nonSelfScopes) ? ["Mức hưởng"] : []),
    ...(can("payroll.manage_pay_component", organizationScope)
      ? ["Khoản lương"]
      : []),
  ];
  const [tab, select] = useState(tabs[0]);

  return (
    <div className="am pp">
      <PageHeader
        title="Lương và chính sách"
        description="Tra cứu cấu hình, mức hưởng và thời gian áp dụng."
      />
      <nav aria-label="Cấu hình lương">
        {tabs.map((t) => (
          <button
            key={t}
            className={
              "button " + (tab === t ? "button-primary" : "button-secondary")
            }
            aria-pressed={tab === t}
            onClick={() => {
              select(t);
            }}
          >
            {t}
          </button>
        ))}
      </nav>
      {tab === "Quy đổi công" && <Work />}
      {tab === "Phân bổ" && <Plans />}
      {tab === "Mức hưởng" && <Assignments />}
      {tab === "Căn cứ OT" && <BasisPolicies />}
      {tab === "Chính sách lương" && <PayPolicies />}
      {tab === "Khoản lương" && <Catalog />}
    </div>
  );
}
type Component = {
  code: string;
  direction: string;
  calculationMethod: string;
  rateBased: boolean;
};
function Catalog() {
  const [kind, filter] = useState(""),
    [search, find] = useState("");
  const { state, data } = useData<Component[]>(root + "pay-components");
  const rows = data?.filter(
    (r) =>
      (!kind || kind === r.direction) &&
      (r.code + " " + names[r.code])
        .toLowerCase()
        .includes(search.toLowerCase().trim()),
  );
  return (
    <section className="panel ws-panel">
      <div className="ws-tools">
        <label>
          Tìm khoản lương
          <input
            type="search"
            value={search}
            placeholder="Tên hoặc mã"
            onChange={(e) => find(e.target.value)}
          />
        </label>
        <label>
          Phân loại
          <select value={kind} onChange={(e) => filter(e.target.value)}>
            <option value="">Tất cả</option>
            <option value="EARNING">Thu nhập</option>
            <option value="DEDUCTION">Khấu trừ</option>
          </select>
        </label>
      </div>
      {state}
      {rows && (
        <>
          <div className="am-stats">
            {["EARNING", "DEDUCTION", "RATE"].map((k, i) => (
              <div key={k}>
                {["Thu nhập", "Khấu trừ", "Gán mức theo nhân viên"][i]}
                <strong>
                  {
                    rows.filter((r) =>
                      i === 2 ? r.rateBased : r.direction === k,
                    ).length
                  }
                </strong>
              </div>
            ))}
          </div>
          {!rows.length && <p>Không có khoản phù hợp.</p>}
          {rows.map((r) => (
            <div className="pp-row" key={r.code}>
              <div>
                <strong>{names[r.code] ?? r.code}</strong>
                <small>{r.code}</small>
              </div>
              <span>{r.direction === "EARNING" ? "Thu nhập" : "Khấu trừ"}</span>
              <span>{methods[r.calculationMethod] ?? r.calculationMethod}</span>
              <span>{r.rateBased ? "Gán theo nhân viên" : "Theo nguồn"}</span>
            </div>
          ))}
        </>
      )}
    </section>
  );
}
