import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { PageHeader, Alert } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useData } from "../my-attendance/data";
import { date, time } from "../my-attendance/format";
import { seconds } from "../leave-balances/units";
import { types, units, statuses, path, type Shift, type Summary } from "./data";
import { Requests } from "./Requests";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "./leave.css";
type Overview = {
  today: string;
  types: string[];
  window: { last: string; day: string; morning: string; afternoon: string };
  calendar: Shift[];
  policy: {
    name: string;
    monthly: number;
    carry: number;
    start: string;
    end: string | null;
    verification: string;
  } | null;
  annual: {
    available: number;
    pending: number;
    used: number;
    yearStart: string;
    closed: boolean;
  } | null;
  compensatorySeconds: number;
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
  const [tab, select] = useState("Đơn của tôi"),
    [month, set] = useState(""),
    [revision, refresh] = useState(0),
    [notice, show] = useState("");
  const { data, state } = useData<Overview>(
    "/api/me/leave" + (month ? "?month=" + month : ""),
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
  return (
    <div className="page ws am lr">
      <PageHeader
        title="Nghỉ phép của tôi"
        description="Theo dõi đơn nghỉ, lịch theo ca và quyền lợi đang áp dụng."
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
      {data && (
        <>
          <div className="summary-grid">
            {Object.entries({
              "Phép khả dụng": data.annual?.available,
              "Đang giữ chỗ": data.annual?.pending,
              "Đã dùng": data.annual?.used,
            }).map(([name, n]) => (
              <div key={name}>
                {name}
                <strong>{n == null ? "Chưa mở quỹ" : n + " ngày"}</strong>
              </div>
            ))}
            <div>
              Nghỉ bù khả dụng
              <strong>{seconds(data.compensatorySeconds)}</strong>
            </div>
          </div>
          {tab === "Chính sách" && (
            <div className="panel ws-panel">
              <h2>{data.policy?.name ?? "Chưa có chính sách phép năm"}</h2>
              {data.policy && (
                <>
                  <p>
                    Từ {date(data.policy.start)}{" "}
                    {data.policy.end && "đến trước " + date(data.policy.end)}
                  </p>
                  <p>
                    Tích lũy {data.policy.monthly} ngày/tháng · Chuyển tối đa{" "}
                    {data.policy.carry} ngày.
                  </p>
                  {["PENDING", "BLOCKED"].includes(
                    data.policy.verification,
                  ) && (
                    <Alert type="warning">
                      Cần xác minh phân công chính sách.
                    </Alert>
                  )}
                </>
              )}
              {data.annual && (
                <p>
                  Quỹ từ {date(data.annual.yearStart)}{" "}
                  {data.annual.closed && "· Đã chốt"}
                </p>
              )}
              <p>
                Loại nghỉ đang dùng ·{" "}
                {data.types.map((t) => types[t] ?? t).join(", ")}
              </p>
              <p>
                Đăng ký đến {date(data.window.last)}. Hạn trong ngày theo giờ
                Việt Nam · Sáng {time(data.window.morning)}, chiều{" "}
                {time(data.window.afternoon)}, cả ngày {time(data.window.day)}.
              </p>
            </div>
          )}
          {tab === "Lịch nghỉ" && (
            <Calendar
              employee={employee}
              month={month || data.today.slice(0, 7)}
              change={set}
              shifts={data.calendar}
            />
          )}
          {tab === "Đơn của tôi" && (
            <Requests {...ctx} available={data.types} />
          )}
        </>
      )}
    </div>
  );
}
function Calendar({
  employee,
  month,
  change,
  shifts,
}: {
  employee: number;
  month: string;
  change: (v: string) => void;
  shifts: Shift[];
}) {
  const end = new Date(month + "-01T00:00:00Z");
  end.setUTCMonth(end.getUTCMonth() + 1, 0);
  const { data, state } = useData<{
    items: Summary[];
    nextBeforeId: number | null;
  }>(
    path(employee) +
      "?from=" +
      month +
      "-01&to=" +
      end.toISOString().slice(0, 10) +
      "&limit=100",
  );
  return (
    <div className="panel ws-panel">
      <form
        className="ws-tools"
        onSubmit={(e) => {
          e.preventDefault();
          change(String(new FormData(e.currentTarget).get("month")));
        }}
      >
        <label>
          Tháng
          <DateTimeField
            kind="month"
            name="month"
            required
            defaultValue={month}
          />
        </label>
        <button className="button button-secondary">Xem tháng</button>
      </form>
      <h3>Ca đã sinh</h3>
      {!shifts.length && <p>Chưa có ca làm việc trong tháng.</p>}
      <div className="lr-days">
        {[...new Set(shifts.map((s) => s.date))].map((d) => (
          <div key={d}>
            <strong>{date(d)}</strong>
            {shifts
              .filter((s) => s.date === d)
              .map((s) => (
                <p key={s.unit}>{units[s.unit]}</p>
              ))}
          </div>
        ))}
      </div>
      <h3>Đơn trong tháng</h3>
      {state}
      {data && !data.items.length && <p>Không có đơn trong tháng.</p>}
      {data?.items.map((r) => (
        <p key={r.id}>
          #{r.id} · {types[r.leaveType]} · {date(r.firstDate)} –{" "}
          {date(r.lastDate)} · {statuses[r.status]}
        </p>
      ))}
      {data?.nextBeforeId && <p>Xem các đơn cũ hơn trong Đơn của tôi.</p>}
    </div>
  );
}
