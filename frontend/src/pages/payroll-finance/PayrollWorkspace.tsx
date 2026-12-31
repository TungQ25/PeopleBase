import { useState } from "react";
import { useSearchParams } from "react-router-dom";
import Payroll from "../payroll/Payroll";
import Finance from "./Finance";
import { useAuth } from "../../context/AuthContext";
import { roleGrant } from "./model";
import "./finance.css";

export default function PayrollWorkspace() {
  const { account, can } = useAuth();
  const core = can("payroll.view", ["ORGANIZATION"]);
  const finance = roleGrant(account?.grants, "payroll.view_payment") || roleGrant(account?.grants, "payroll.view_adjustment");
  return <Workspace key={JSON.stringify([account?.accountId, account?.grants])} core={core} finance={finance} />;
}
function Workspace({ core, finance }: { core: boolean; finance: boolean }) {
  const [params] = useSearchParams();
  const [tab, select] = useState(finance && params.get("workspace") === "finance" ? "finance" : core ? "core" : "finance");
  return <><nav className="pf-switch" aria-label="Nghiệp vụ lương">
    {core && <button className="button button-secondary" aria-pressed={tab === "core"} onClick={() => select("core")}>Kỳ lương</button>}
    {finance && <button className="button button-secondary" aria-pressed={tab === "finance"} onClick={() => select("finance")}>Tài chính và thanh toán</button>}
  </nav>{tab === "core" && core ? <Payroll /> : finance ? <Finance /> : null}</>;
}
