import { useState } from "react";
import { useSearchParams } from "react-router-dom";
import { useAuth } from "../../context/AuthContext";
import { PageHeader, Alert } from "../../components/Common";
import { root, useList } from "./common";
import { Shifts, type Shift } from "./Shifts";
import "./schedule.css";

export function SchedulePage() {
  const { account, can } = useAuth();
  const [params, change] = useSearchParams();
  const [notice, set] = useState("");
  const [revision, refresh] = useState(0);
  const manage = can("attendance.manage_schedule", ["ORGANIZATION"]);
  const tabs = [{ id: "shifts", label: "Ca làm việc", allowed: manage }].filter(
    (t) => t.allowed,
  );
  const active = tabs.find((t) => t.id === params.get("tab")) ?? tabs[0];
  function saved(message: string) {
    set(message);
    refresh((n) => n + 1);
  }
  if (!active) return null;
  return (
    <div className="page ws">
      <PageHeader
        title="Lịch làm việc"
        description="Thiết lập ca và quản lý lịch theo ngày hiệu lực."
      />
      <nav aria-label="Quản lý lịch">
        {tabs.map((t) => (
          <button
            key={t.id}
            aria-current={active === t ? "page" : undefined}
            onClick={() => {
              set("");
              change({ tab: t.id });
            }}
          >
            {t.label}
          </button>
        ))}
      </nav>
      {notice && (
        <Alert type="success" onClose={() => set("")}>
          {notice}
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
        {active.id === "shifts" && <Catalog saved={saved} />}
      </section>
    </div>
  );
}
function Catalog({ saved }: { saved: (m: string) => void }) {
  const shifts = useList<Shift[]>(root + "shifts");
  return (
    <div className="panel ws-panel">
      {shifts.state ?? <Shifts saved={saved} items={shifts.data ?? []} />}
    </div>
  );
}
