import { Compensatory } from "./Compensatory";
import { Annual } from "./Annual";
import { Assignments } from "./Assignments";
import { Policies } from "./Policies";
import { useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { Alert, PageHeader } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { navigationItems, navigationState } from "../../routes/navigation";
import { LeaveTypes } from "./LeaveTypes";
import { LeaveReconciliation } from "./LeaveReconciliation";
import type { AnnualSelection } from "./annualData";
import { routeId } from "../overtime/outcomeData";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "./leave.css";
const approvals = navigationItems.find((item) => item.id === "leave-approvals");

export default function LeaveBalances() {
  const { can, account } = useAuth();
  const [params] = useSearchParams();
  const canOpenApprovals = approvals && navigationState(
    account?.grants, approvals, undefined, account?.navigationContext,
  ) === "enabled";
  const tabs = [
    { name: "Loại nghỉ", permission: "manage_policy" },
    { name: "Chính sách", permission: "manage_policy" },
    { name: "Phân công", permission: "manage_assignment" },
    { name: "Quỹ phép năm", permission: "administer_balance" },
    { name: "Quỹ nghỉ bù", permission: "view_compensatory" },
    { name: "Đối soát", permission: "administer_balance" },
  ].filter((t) => can("leave." + t.permission, ["ORGANIZATION"]));
  const [tab, set] = useState(() => params.get("tab") === "annual" ? "Quỹ phép năm"
    : params.get("tab") === "compensatory" ? "Quỹ nghỉ bù" : ""),
    [notice, show] = useState(""),
    [revision, refresh] = useState(0);
  const [reconciliation, setReconciliation] = useState<AnnualSelection>();
  const active = tabs.find((t) => t.name === tab)?.name ?? tabs[0]?.name;
  function done(text: string) {
    show(text);
    refresh((n) => n + 1);
  }
  return (
    <div className="page ws am leave">
      <PageHeader
        title="Loại nghỉ và quỹ phép"
        description={active === "Chính sách"
          ? "Thiết lập mức phép năm, tích lũy theo tháng và hạn mức chuyển năm."
          : active === "Phân công" ? "Phân công chính sách phép năm theo ngày hiệu lực và xem lịch sử."
            : active === "Quỹ phép năm" ? "Quỹ phép đã ghi nhận theo từng năm phép của nhân viên."
              : active === "Đối soát" ? "Đối soát tích lũy, chuyển năm và phần phép giữ chỗ."
                : active === "Quỹ nghỉ bù" ? "Chính sách quy đổi, nguồn tăng ca và sổ nghỉ bù theo nhân viên."
                : "Cấu hình loại nghỉ, chính sách và số dư phép của nhân viên."}
        action={canOpenApprovals && (
          <Link className="button button-secondary" to={approvals.to}>
            {approvals.label}
          </Link>
        )}
      />
      <nav className="page-tabs" aria-label="Quản lý nghỉ phép">
        {tabs.map((t) => (
          <button
            key={t.name}
            type="button"
            aria-current={t.name === active ? "page" : undefined}
            onClick={() => {
              show("");
              if (active !== t.name) setReconciliation(undefined);
              set(t.name);
            }}
          >
            {t.name}
          </button>
        ))}
      </nav>
      {notice && (
        <Alert type="success" onClose={() => show("")}>
          {notice}
        </Alert>
      )}
      <section
        key={JSON.stringify([account?.accountId, account?.grants, active])}
      >
        {active === "Chính sách" && (
          <Policies revision={revision} done={done} />
        )}
        {active === "Phân công" && (
          <Assignments revision={revision} done={done} />
        )}
        {active === "Quỹ phép năm" && (
          <Annual revision={revision} done={done} reconcile={(selection) => {
            show("");
            setReconciliation(selection);
            set("Đối soát");
            window.scrollTo(0, 0);
          }} />
        )}
        {active === "Đối soát" && (
          <LeaveReconciliation revision={revision} done={done} initial={reconciliation}
            approvals={canOpenApprovals ? approvals.to : undefined} />
        )}
        {active === "Quỹ nghỉ bù" && (
          <Compensatory revision={revision} done={done}
            initialEmployee={params.get("tab") === "compensatory" ? routeId(params.get("employeeId")) : undefined}
            initialConfirmation={params.get("tab") === "compensatory" ? routeId(params.get("confirmationId")) : undefined} />
        )}
        {active === "Loại nghỉ" && <LeaveTypes revision={revision} done={done} />}
      </section>
    </div>
  );
}
