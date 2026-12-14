import { Cycles } from "../attendance/Cycles";
import { Periods } from "../attendance/Periods";
import { canViewPeriods } from "../../routes/permissions";
import { WorkDays } from "./WorkDays";
import { Calendar } from "./Calendar";
import { Assignments } from "./Assignments";
import { useState } from "react";
import { canOpenRoute } from "../../routes/permissions";
import { Link, useSearchParams } from "react-router-dom";
import { useAuth } from "../../context/AuthContext";
import { PageHeader, Alert } from "../../components/Common";
import { root, useList } from "./data";

import { Shifts, type Shift } from "./Shifts";

import { Schedules, type Schedule } from "./Schedules";

import "./schedule.css";

export function SchedulePage() {
  const { account, can } = useAuth();
  const [params, change] = useSearchParams();
  const [notice, set] = useState<{ tab: string; message: string }>();
  const [revision, refresh] = useState(0);
  const manage = can("attendance.manage_schedule", ["ORGANIZATION"]);
  const tabs = [
    { id: "week", label: "Lịch tuần", allowed: manage },
    { id: "shifts", label: "Ca làm việc", allowed: manage },
    {
      id: "assign",
      label: "Phân công",
      allowed: can("attendance.manage_assignment", ["ORGANIZATION"]),
    },
    {
      id: "calendar",
      label: "Ngày nghỉ",
      allowed: can("attendance.manage_calendar", ["ORGANIZATION"]),
    },
    {
      id: "days",
      label: "Lịch nhân viên",
      allowed:
        can("attendance.preview_schedule", ["ORGANIZATION"]) ||
        can("attendance.view_schedule_source", [
          "TEAM",
          "DEPARTMENT",
          "ORGANIZATION",
        ]),
    },
    {
      id: "cycles",
      label: "Chu kỳ công",
      allowed: can("attendance.manage_cycle", ["ORGANIZATION"]),
    },
    {
      id: "periods",
      label: "Kỳ công",
      allowed: canViewPeriods(account?.grants),
    },
  ].filter((t) => t.allowed);
  const active = tabs.find((t) => t.id === params.get("tab")) ?? tabs[0];
  const descriptions: Record<string, string> = {
    week: "Quản lý lịch tuần và các ca làm việc dùng chung.",
    shifts: "Thiết lập giờ làm việc và khoảng nhận giờ vào, ra.",
    assign: "Theo dõi lịch làm việc của nhân viên theo ngày hiệu lực.",
    calendar: "Quản lý ngày nghỉ cả ngày trên lịch làm việc.",
    days: "Xem trước, sinh lịch và kiểm tra lịch hiệu lực của từng nhân viên.",
  };
  function saved(message: string) {
    set({ tab: active.id, message });
    refresh((n) => n + 1);
  }
  if (!active) return null;
  return (
    <div className="page ws">
      <PageHeader
        title="Lịch làm việc"
        description={
          descriptions[active.id] ??
          "Thiết lập ca và quản lý lịch theo ngày hiệu lực."
        }
        action={
          descriptions[active.id] &&
          canOpenRoute(account?.grants, "attendance") ? (
            <Link className="button button-secondary" to="/attendance">
              Quản lý chấm công
            </Link>
          ) : undefined
        }
      />
      <nav aria-label="Quản lý lịch">
        {tabs.map((t) => (
          <button
            key={t.id}
            aria-current={active === t ? "page" : undefined}
            onClick={() => {
              set(undefined);
              change({ tab: t.id });
            }}
          >
            {t.label}
          </button>
        ))}
      </nav>
      {notice?.tab === active.id && (
        <Alert type="success" onClose={() => set(undefined)}>
          {notice.message}
        </Alert>
      )}
      <section
        className={descriptions[active.id] ? "ws-config" : undefined}
        key={JSON.stringify([
          account?.accountId,
          account?.grants,
          active.id,
          revision,
        ])}
      >
        {(active.id === "week" || active.id === "shifts") && (
          <Catalog saved={saved} week={active.id === "week"} />
        )}
        {active.id === "assign" && <Assignments />}
        {active.id === "calendar" && <Calendar />}
        {active.id === "cycles" && <Cycles />}
        {active.id === "periods" && <Periods />}
        {active.id === "days" && <WorkDays />}
      </section>
    </div>
  );
}
function Catalog({
  saved,
  week,
}: {
  week: boolean;
  saved: (m: string) => void;
}) {
  const shifts = useList<Shift[]>(root + "shifts");
  const schedules = useList<Schedule[]>(week ? root + "work-schedules" : null);
  if (week)
    return (
      shifts.state ??
      schedules.state ?? (
        <Schedules
          shifts={shifts.data ?? []}
          items={schedules.data ?? []}
          saved={saved}
        />
      )
    );
  return (
    <div className="panel ws-panel">
      {shifts.state ?? <Shifts saved={saved} items={shifts.data ?? []} />}
    </div>
  );
}
