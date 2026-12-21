import { useState } from "react";
import { useSearchParams } from "react-router-dom";
import { useAuth } from "../../context/AuthContext";
import { PageHeader, Alert } from "../../components/Common";
import { PersonalCalendar } from "./PersonalCalendar";
import { PersonalPolicy } from "./PersonalPolicy";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import type { AnnualBalance } from "../leave-balances/annualData";
import { leaveYearLabel, type CompensatoryBalance, type LeaveYear } from "./data";
import { PersonalDraft } from "./PersonalDraft";
import { PersonalBalances } from "./PersonalBalances";
import { PersonalRequests } from "./PersonalRequests";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "./leave.css";
type Overview = {
  today: string;
  types: string[];
  annual: AnnualBalance | null;
  years: LeaveYear[];
  compensatory: CompensatoryBalance | null;
};
export default function LeavePage() {
  const { account } = useAuth();
  return account?.employeeId ? (
    <Personal
      key={JSON.stringify([account.accountId, account.grants])}
      employee={account.employeeId}
    />
  ) : null;
}
function Personal({ employee }: { employee: number }) {
  const { can } = useAuth();
  const [params] = useSearchParams();
  const [tab, select] = useState("Đơn của tôi"),
    [revision, refresh] = useState(0),
    [notice, show] = useState("");
  const [yearStart, selectYear] = useState("");
  const [creating, open] = useState(() => params.get("action") === "create" && can("leave.create", ["SELF"]));
  const requests = tab === "Đơn của tôi";
  const filters = new URLSearchParams();
  if (requests && yearStart) filters.set("yearStart",yearStart);
  const { data, state } = useData<Overview>(
    requests ? "/api/me/leave" + (filters.size ? "?" + filters : "") : null,
    revision,
  );
  const ctx = {
    employee,
    revision,
    done: (text: string) => {
      show(text);
      refresh((n) => n + 1);
    },
  };
  const currentYear = data?.years.find((year) => year.yearStart <= data.today && year.nextYearStart > data.today);
  const otherYears = data?.years.filter((year) => year.yearStart !== currentYear?.yearStart);
  return (
    <div className="page ws am lr">
      <PageHeader
        title="Nghỉ phép của tôi"
        description="Theo dõi đơn nghỉ, lịch theo ca và quyền lợi đang áp dụng."
        action={requests && (
          <div className="personal-leave-toolbar">
            <label>Năm phép
              <select aria-label="Năm phép" value={yearStart} disabled={!data && !yearStart}
                onChange={(event) => selectYear(event.target.value)}>
                <option value="">{currentYear ? leaveYearLabel(currentYear) : "Kỳ hiện tại"}</option>
                {otherYears?.map((year) => <option key={year.yearStart} value={year.yearStart}>{leaveYearLabel(year)}</option>)}
                {yearStart && !otherYears?.some((year) => year.yearStart === yearStart) && (
                  <option value={yearStart}>Từ {date(yearStart)}</option>
                )}
              </select>
            </label>
            {data && can("leave.create", ["SELF"]) && (
              <button type="button" className="button button-primary" onClick={() => open(true)}>Tạo đơn nghỉ</button>
            )}
          </div>
        )}
      />
      <nav className="page-tabs page-tabs-filled" aria-label="Nghỉ phép cá nhân">
        {["Đơn của tôi", "Lịch nghỉ", "Chính sách"].map((t) => (
          <button
            key={t}
            aria-current={t === tab ? "page" : undefined}
            onClick={() => select(t)}
          >
            {t}
          </button>
        ))}
      </nav>
      {notice && (
        <Alert type="info" onClose={() => show("")}>
          {notice}
        </Alert>
      )}
      {state}
      {data && requests && <PersonalBalances annual={data.annual} compensatory={data.compensatory} />}
      {requests && <PersonalRequests {...ctx} />}
      {data && requests && creating && can("leave.create", ["SELF"]) && <PersonalDraft {...ctx} close={() => open(false)} />}
      {tab === "Lịch nghỉ" && <PersonalCalendar revision={revision} />}
      {tab === "Chính sách" && <PersonalPolicy revision={revision} />}
    </div>
  );
}
