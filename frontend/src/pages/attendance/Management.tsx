import "../schedules/schedule.css";
import { Exceptions } from "./Exceptions";
import { Devices } from "./Devices";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { Missing } from "./Missing";
import { Manual } from "./Manual";
import { useState } from "react";
import { Alert, Modal, PageHeader } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { EmployeePicker } from "../schedules/EmployeePicker";
import { useData, message } from "../my-attendance/data";
import {
  date,
  duration,
  eventTime,
  label,
  nextDate,
  range,
} from "../my-attendance/format";
import { timestamp } from "../../utils/localDateTime";
import "./management.css";

export function Management() {
  const { can } = useAuth();
  const [devices, set] = useState(false);
  const approve = can("attendance.approve_device_change", nonSelfScopes);
  return (
    <div className="am">
      <PageHeader
        title="Quản lý chấm công"
        description="Chọn nhân viên để đối chiếu kết quả theo ca với dữ liệu chấm công."
      />
      {approve && (
        <div className="ws-tools">
          <button
            className={
              "button " + (devices ? "button-secondary" : "button-primary")
            }
            onClick={() => set(false)}
          >
            Công nhân viên
          </button>
          <button
            className={
              "button " + (devices ? "button-primary" : "button-secondary")
            }
            onClick={() => set(true)}
          >
            Đổi thiết bị
          </button>
        </div>
      )}
      {approve && devices ? (
        <Devices />
      ) : (
        <EmployeePicker>{(id) => <Workspace id={id} />}</EmployeePicker>
      )}
    </div>
  );
}

type Shift = {
  slot: string;
  completion: string;
  presence: string;
  requirement: string;
  effectiveCheckIn: string | null;
  effectiveCheckOut: string | null;
  normalWorkingSeconds: number | null;
  lateSeconds: number;
  earlyLeaveSeconds: number;
  lateViolation: boolean;
  earlyLeaveViolation: boolean;
};
function outcome(s: Shift) {
  return [...new Set([label(s.completion), label(s.presence)])].join(" · ");
}
type Day = {
  workDate: string;
  status: string;
  openBlockingIssues: { id: number; code: string }[];
  calculation: {
    results: Shift[];
    reason: string;
    revisionNo: number;
    calculatedAt: string;
    scheduleId: number;
    matches: { logId: number; eventAt: string; status: string; slot: string }[];
  } | null;
};
export type Version = {
  eventAt: string;
  reason: string;
  revisionNo: number;
  voided: boolean;
  recordedAt: string;
  actorId: number;
};
export type Log = {
  workDate: string;
  logId: number;
  source: string;
  eventType: string;
  effective: Version;
};
export type Page<T> = { items: T[]; total: number; page: number; size: number };
export type Context = {
  id: number;
  base: string;
  period: string;
  revision: number;
  done: (s: string) => void;
};
export function Pager({
  data,
  page,
  change,
}: {
  data: Page<unknown>;
  page: number;
  change: (p: number) => void;
}) {
  return (
    <div className="ws-tools">
      <span>
        {data.total} mục · Trang {page + 1}
      </span>
      <button
        className="text-button"
        disabled={!page}
        onClick={() => change(page - 1)}
      >
        Trước
      </button>
      <button
        className="text-button"
        disabled={(page + 1) * data.size >= data.total}
        onClick={() => change(page + 1)}
      >
        Sau
      </button>
    </div>
  );
}
function Workspace({ id }: { id: number }) {
  const [tab, go] = useState("Tra cứu công");
  const today = new Intl.DateTimeFormat("sv-SE", {
    timeZone: "Asia/Ho_Chi_Minh",
  }).format(new Date());
  const [period, set] = useState(() =>
      new URLSearchParams(range(nextDate(today, -6), today)).toString(),
    ),
    [error, fail] = useState(""),
    [revision, refresh] = useState(0),
    [notice, show] = useState("");
  const ctx = {
    id,
    base: "/api/attendance/employees/" + id,
    period,
    revision,
    done: (s: string) => {
      show(s);
      refresh((n) => n + 1);
    },
  };
  return (
    <>
      <form
        className="ws-tools"
        onSubmit={(e) => {
          e.preventDefault();
          const f = new FormData(e.currentTarget);
          try {
            set(
              new URLSearchParams(
                range(String(f.get("from")), String(f.get("last"))),
              ).toString(),
            );
            fail("");
            show("");
            refresh((n) => n + 1);
          } catch (err) {
            fail(message(err));
          }
        }}
      >
        <label>
          Từ ngày
          <DateTimeField
            name="from"
            defaultValue={nextDate(today, -6)}
            required
          />
        </label>
        <label>
          Đến ngày
          <DateTimeField name="last" defaultValue={today} required />
        </label>
        <button className="button button-primary">Tra cứu</button>
      </form>
      {error && <Alert>{error}</Alert>}
      {notice && (
        <Alert type="success" onClose={() => show("")}>
          {notice}
        </Alert>
      )}
      <div className="ws-tools">
        {["Tra cứu công", "Đơn quên công", "Ngoại lệ"].map((t) => (
          <button
            key={t}
            className={
              "button " + (t === tab ? "button-primary" : "button-secondary")
            }
            onClick={() => go(t)}
          >
            {t}
          </button>
        ))}
      </div>
      <section key={period + revision}>
        {tab === "Ngoại lệ" ? (
          <Exceptions {...ctx} />
        ) : tab === "Đơn quên công" ? (
          <Missing {...ctx} />
        ) : (
          <Overview {...ctx} />
        )}
      </section>
    </>
  );
}
function Overview(ctx: Context) {
  const { base, period } = ctx;
  const [day, select] = useState<Day>(),
    [filter, choose] = useState(""),
    [slot, shift] = useState(""),
    [page, turn] = useState(0);
  const { data, state } = useData<{ days: Day[] }>(base + "/results?" + period);
  const rows =
    data?.days.flatMap((d) =>
      d.calculation?.results.length
        ? d.calculation.results.map((s) => ({ d, s: s as Shift | undefined }))
        : [{ d, s: undefined }],
    ) ?? [];
  const visible = rows.filter(
    ({ s, d }) =>
      (!slot || s?.slot === slot) &&
      (!filter ||
        [
          s?.completion,
          s?.presence,
          d.status,
          d.openBlockingIssues.length ? "BLOCK" : "",
        ].includes(filter)),
  );
  return (
    <>
      {state}
      {data && (
        <>
          <div className="am-stats">
            {[
              ["Ngày tra cứu", data.days.length],
              ["Ca đã tính", rows.filter((x) => x.s).length],
              [
                "Đủ lượt",
                rows.filter((x) => x.s?.completion === "COMPLETE").length,
              ],
              [
                "Thiếu lượt",
                rows.filter((x) => x.s?.completion === "INCOMPLETE").length,
              ],
              [
                "Ngày bị chặn",
                data.days.filter((x) => x.openBlockingIssues.length).length,
              ],
            ].map(([name, n]) => (
              <div key={name}>
                {name}
                <strong>{n}</strong>
              </div>
            ))}
          </div>
          <div className="ws-tools">
            <label>
              Ca
              <select
                value={slot}
                onChange={(e) => {
                  shift(e.target.value);
                  turn(0);
                }}
              >
                <option value="">Tất cả</option>
                {["MORNING_SHIFT", "AFTERNOON_SHIFT"].map((v) => (
                  <option key={v} value={v}>
                    {label(v)}
                  </option>
                ))}
              </select>
            </label>
            <label>
              Kết quả
              <select
                value={filter}
                onChange={(e) => {
                  choose(e.target.value);
                  turn(0);
                }}
              >
                <option value="">Tất cả</option>
                <option value="BLOCK">Có điều kiện chặn</option>
                {Array.from(
                  new Set(
                    rows.flatMap(({ s, d }) => [
                      d.status,
                      s?.presence,
                      s?.completion,
                    ]),
                  ),
                ).map(
                  (v) =>
                    v && (
                      <option key={v} value={v}>
                        {label(v)}
                      </option>
                    ),
                )}
              </select>
            </label>
          </div>
          {!visible.length ? (
            <p>Không có kết quả phù hợp.</p>
          ) : (
            <div className="am-scroll">
              <table>
                <thead>
                  <tr>
                    {[
                      "Ngày",
                      "Ca",
                      "Vào · Ra",
                      "Thời lượng",
                      "Kết quả",
                      "",
                    ].map((t) => (
                      <th key={t}>{t}</th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {visible.slice(page * 14, page * 14 + 14).map(({ s, d }) => (
                    <tr key={d.workDate + s?.slot}>
                      <td>{date(d.workDate)}</td>
                      <td>{s ? label(s.slot) : "—"}</td>
                      <td>
                        {eventTime(s?.effectiveCheckIn)} ·{" "}
                        {eventTime(s?.effectiveCheckOut)}
                      </td>
                      <td>{duration(s?.normalWorkingSeconds)}</td>
                      <td>
                        {s ? outcome(s) : label(d.status)}
                        {d.openBlockingIssues.length > 0 && (
                          <strong> · Ngày bị chặn</strong>
                        )}
                      </td>
                      <td>
                        <button
                          className="text-button"
                          onClick={() => select(d)}
                        >
                          Chi tiết
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          {visible.length > 14 && (
            <Pager
              data={{ total: visible.length, page, size: 14, items: [] }}
              page={page}
              change={turn}
            />
          )}
          {day && (
            <Modal
              title={"Công ngày " + date(day.workDate)}
              onClose={() => select(undefined)}
            >
              <div className="am-detail">
                <p>{label(day.status)}</p>
                {day.calculation && (
                  <>
                    <p>
                      Lịch #{day.calculation.scheduleId} · Lần tính{" "}
                      {day.calculation.revisionNo} ·{" "}
                      {timestamp(day.calculation.calculatedAt)}
                    </p>
                    <p>{day.calculation.reason}</p>
                    {day.calculation.results.map((s) => (
                      <section key={s.slot}>
                        <h3>
                          {label(s.slot)} · {label(s.requirement)}
                        </h3>
                        <p>{outcome(s)}</p>
                        <p>
                          {eventTime(s.effectiveCheckIn)} –{" "}
                          {eventTime(s.effectiveCheckOut)} ·{" "}
                          {duration(s.normalWorkingSeconds)}
                        </p>
                        <p>
                          Muộn {s.lateSeconds ?? "—"} giây{" "}
                          {s.lateViolation && "(vi phạm)"} · Về sớm{" "}
                          {s.earlyLeaveSeconds ?? "—"} giây{" "}
                          {s.earlyLeaveViolation && "(vi phạm)"}
                        </p>
                      </section>
                    ))}
                    {day.calculation.matches.map((m) => (
                      <p key={m.logId}>
                        #{m.logId} · {timestamp(m.eventAt)} · {label(m.status)}
                      </p>
                    ))}
                  </>
                )}
                {day.openBlockingIssues.map((i) => (
                  <p key={i.id}>
                    Chặn #{i.id} · {i.code}
                  </p>
                ))}
              </div>
            </Modal>
          )}
        </>
      )}
      <Logs {...ctx} />
      <Tasks {...ctx} />
    </>
  );
}
function Logs(ctx: Context) {
  const { base, period } = ctx;
  const [page, turn] = useState(0),
    [log, open] = useState<Log>(),
    [rev, set] = useState(0);
  const list = useData<{ logs: Page<Log> }>(
    base + "/logs?" + period + "&page=" + page,
  );
  const history = useData<{ raw: Version; revisions: Page<Version> }>(
    log ? base + "/logs/" + log.logId + "?page=" + rev : null,
  );
  return (
    <>
      <h3>Dữ liệu chấm công</h3>
      <Manual ctx={ctx} />
      {list.state}
      {list.data && (
        <>
          {!list.data.logs.total && <p>Chưa có lượt chấm công.</p>}
          {list.data.logs.items.map((l) => (
            <div className="am-line" key={l.logId}>
              <span>
                #{l.logId} · {timestamp(l.effective.eventAt)} ·{" "}
                {label(l.eventType)} · {label(l.source)}{" "}
                {l.effective.voided && " · Đã hủy"}
              </span>
              <button
                className="text-button"
                onClick={() => {
                  set(0);
                  open(l);
                }}
              >
                Lịch sử
              </button>
              <Manual ctx={ctx} log={l} />
            </div>
          ))}
          <Pager data={list.data.logs} page={page} change={turn} />
        </>
      )}
      {log && (
        <Modal
          title={"Lịch sử lượt #" + log.logId}
          onClose={() => open(undefined)}
        >
          <div className="am-detail">
            {history.state}
            {history.data && (
              <>
                <p>
                  Gốc · {timestamp(history.data.raw.eventAt)} ·{" "}
                  {history.data.raw.reason}
                </p>
                {history.data.revisions.items.map((r) => (
                  <p key={r.revisionNo}>
                    Phiên {r.revisionNo} · {timestamp(r.eventAt)} ·{" "}
                    {r.voided ? "Đã hủy" : "Ghi nhận"} bởi #{r.actorId} lúc{" "}
                    {timestamp(r.recordedAt)} · {r.reason}
                  </p>
                ))}
                <Pager data={history.data.revisions} page={rev} change={set} />
              </>
            )}
          </div>
        </Modal>
      )}
    </>
  );
}

function Tasks({ base, period }: Context) {
  const [revision, set] = useState(0);
  const { data, state } = useData<
    {
      workDate: string;
      state: string;
      completedSequence: number;
      requestedSequence: number;
    }[]
  >(revision ? base + "/automation?" + period : null, revision);
  const names: Record<string, string> = {
    DONE: "Hoàn thành",
    READY: "Đang chờ",
    RUNNING: "Đang tính",
    WAITING: "Chờ dữ liệu",
    FAILED: "Thất bại",
  };
  return (
    <>
      <button className="text-button" onClick={() => set((n) => n + 1)}>
        Kiểm tra tác vụ tính lại
      </button>
      {state}
      {data && !data.length && <p>Không có tác vụ trong khoảng này.</p>}
      {data?.map((t) => (
        <p key={t.workDate}>
          {date(t.workDate)} · {names[t.state] ?? t.state} ·{" "}
          {t.completedSequence}/{t.requestedSequence}
        </p>
      ))}
    </>
  );
}
