import { useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { Alert, PageHeader } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { vi } from "../../locale/vi";
import { navigationItems, navigationState } from "../../routes/navigation";
import { canViewPeriods } from "../../routes/permissions";
import { Cycles } from "../attendance/Cycles";
import { Periods } from "../attendance/Periods";
import { Assignments } from "./Assignments";
import { Calendar } from "./Calendar";
import { Schedules } from "./Schedules";
import { Shifts, type Shift } from "./Shifts";
import { WorkDays } from "./WorkDays";
import { root, useList } from "./data";

import "./schedule.css";

const attendanceRecords = navigationItems.find(
  (item) => item.id === "attendance-management",
);

export function SchedulePage() {
  const { account, can } = useAuth();
  const [params, change] = useSearchParams();
  const [notice, set] = useState<{ tab: string; message: string }>();
  const [revision, refresh] = useState(0);
  const manage = can("attendance.manage_schedule", ["ORGANIZATION"]);
  const canAssign = can("attendance.manage_assignment", ["ORGANIZATION"]);
  const canSeeDays =
    can("attendance.preview_schedule", ["ORGANIZATION"]) ||
    can("attendance.view_schedule_source", [
      "TEAM",
      "DEPARTMENT",
      "ORGANIZATION",
    ]);
  const tabs = [
    { id: "week", label: "Lịch làm việc", allowed: manage },
    { id: "shifts", label: "Ca làm việc", allowed: manage },
    {
      id: "assign",
      label: "Phân công",
      allowed: canAssign || canSeeDays,
    },
    {
      id: "calendar",
      label: "Ngày nghỉ",
      allowed: can("attendance.manage_calendar", ["ORGANIZATION"]),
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
  const tab = params.get("tab");
  const active =
    tabs.find((t) => t.id === (tab === "days" && canSeeDays ? "assign" : tab)) ??
    tabs[0];
  if (!active) return null;
  const showDays =
    canSeeDays &&
    (!canAssign || tab === "days" || params.get("view") === "employee-schedule");
  const canOpenRecords =
    attendanceRecords &&
    navigationState(
      account?.grants,
      attendanceRecords,
      undefined,
      account?.navigationContext,
    ) === "enabled";

  function saved(message: string) {
    set({ tab: active.id, message });
    refresh((n) => n + 1);
  }
  return (
    <div className="page ws">
      <PageHeader
        title={vi.navigation.workScheduleAndClosing}
        description={
          active.id === "shifts"
            ? "Thiết lập giờ ca, cửa sổ nhận diện chấm công và số phút cho phép."
            : active.id === "assign"
              ? "Theo dõi lịch làm việc của nhân viên theo ngày hiệu lực."
              : active.id === "calendar"
                ? "Quản lý ngày nghỉ cả ngày và ảnh hưởng đến lịch chấm công."
                : active.id === "cycles"
                  ? "Thiết lập quy tắc ngày công và lịch làm việc áp dụng."
                  : active.id === "periods"
                    ? "Rà soát điều kiện chốt và theo dõi tính lại kỳ công."
                    : "Quản lý lịch làm việc dùng chung và kỳ công."
        }
        action={
          canOpenRecords && (
            <Link className="button button-secondary" to={attendanceRecords.to}>
              {attendanceRecords.label}
            </Link>
          )
        }
      />
      <nav className="page-tabs" aria-label="Quản lý lịch">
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
        key={JSON.stringify([
          account?.accountId,
          account?.grants,
          active.id,
          revision,
        ])}
      >
        {active.id === "week" && <Schedules saved={saved} />}
        {active.id === "shifts" && <ShiftCatalog saved={saved} />}
        {active.id === "assign" && (
          <>
            {canAssign && canSeeDays && (
              <div className="ws-bar ws-assignment-view">
                <button
                  type="button"
                  className="button button-secondary"
                  onClick={() =>
                    change(
                      showDays
                        ? { tab: "assign" }
                        : { tab: "assign", view: "employee-schedule" },
                    )
                  }
                >
                  {showDays ? "Về phân công" : "Xem lịch nhân viên"}
                </button>
              </div>
            )}
            {showDays ? <WorkDays /> : <Assignments canSeeDays={canSeeDays} />}
          </>
        )}
        {active.id === "calendar" && <Calendar />}
        {active.id === "cycles" && <Cycles />}
        {active.id === "periods" && <Periods />}
      </section>
    </div>
  );
}
function ShiftCatalog({ saved }: { saved: (message: string) => void }) {
  const shifts = useList<Shift[]>(root + "shifts");
  return (
    <div className="ws-shift-catalog">
      {shifts.state ?? <Shifts saved={saved} items={shifts.data ?? []} />}
    </div>
  );
}
