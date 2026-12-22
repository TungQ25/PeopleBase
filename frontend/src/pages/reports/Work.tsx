import { useData } from "../my-attendance/data";
import { date, time, label, duration, nextDate } from "../my-attendance/format";
import { timestamp } from "../../utils/localDateTime";
import { statuses, units, types as leaveTypes } from "../leave-requests/data";
import { states, types } from "../overtime/model";
import type { Kind } from "./Reports";
type Day = {
  workDate: string;
  status: string;
  calculation: null | {
    id: number;
    revisionNo: number;
    sourceType: string;
    sourceRevisionNo: number;
    results: {
      slot: string;
      requirement: string;
      completion: string;
      presence: string | null;
      normalWorkingSeconds: number | null;
      lateViolation: boolean;
      earlyLeaveViolation: boolean;
    }[];
  };
};
type Slot = { date: string; unit: string };
type Row = { code: string; version: number; status: string };
type Leave = {
  effectiveSlots: number;
  requests: (Row & { type: string; requested: Slot[]; effective: Slot[] })[];
};
type Ot = {
  confirmedSeconds: number | null;
  confirmedLines: number;
  otherLines: number;
  requests: (Row & {
    details: {
      date: string;
      requestedStart: string;
      requestedEnd: string;
      approvedStart: string | null;
      approvedEnd: string | null;
      status: string | null;
      confirmationVersion: number | null;
      confirmedSeconds: number | null;
      outcome: string | null;
      needsReview: boolean;
    }[];
  })[];
};
export function Work({
  kind,
  employee,
  from,
  to,
  revision,
}: {
  kind: Kind;
  employee: number;
  from: string;
  to: string;
  revision: number;
}) {
  const path =
    "/api/reports/employees/" +
    employee +
    "/" +
    kind +
    "?from=" +
    from +
    "&to=" +
    to;
  if (kind === "attendance")
    return (
      <Attendance
        path={
          "/api/attendance/employees/" +
          employee +
          "/results?from=" +
          from +
          "&to=" +
          nextDate(to)
        }
        revision={revision}
      />
    );
  return kind === "leave" ? (
    <Absence path={path} revision={revision} />
  ) : (
    <Overtime path={path} revision={revision} />
  );
}
type Props = { path: string; revision: number };
function Attendance({ path, revision }: Props) {
  const { state, data } = useData<{ days: Day[]; observedAt: string }>(
    path,
    revision,
  );
  if (!data) return state;
  const shifts = data.days.flatMap((d) => d.calculation?.results ?? []);
  return (
    <>
      <p>
        Kết quả hiện hành lúc {timestamp(data.observedAt)}. Công hưởng lương đã
        chốt xem trên phiếu lương.
      </p>
      {shifts.length ? (
        <div className="summary-grid">
          <div>
            Ca có kết quả<strong>{shifts.length}</strong>
          </div>
          <div>
            Có mặt đủ lượt
            <strong>
              {
                shifts.filter(
                  (s) =>
                    s.completion === "COMPLETE" && s.presence === "ATTENDED",
                ).length
              }
            </strong>
          </div>
          <div>
            Thiếu lượt
            <strong>
              {shifts.filter((s) => s.completion === "INCOMPLETE").length}
            </strong>
          </div>
        </div>
      ) : (
        <p>Chưa có kết quả ca trong khoảng này.</p>
      )}
      {data.days.map((d) => (
        <div key={d.workDate} className="pr-box">
          <strong>
            {date(d.workDate)} · {label(d.status)}
          </strong>
          {d.calculation && (
            <>
              <small>
                Phép tính #{d.calculation.id} v{d.calculation.revisionNo} ·{" "}
                {d.calculation.sourceType} v{d.calculation.sourceRevisionNo}
              </small>
              {d.calculation.results.map((s) => (
                <p key={s.slot}>
                  {label(s.slot)} · {label(s.requirement)} ·{" "}
                  {label(s.completion)} · {label(s.presence)} ·{" "}
                  {duration(s.normalWorkingSeconds)}{" "}
                  {s.lateViolation && "· Đi muộn"}{" "}
                  {s.earlyLeaveViolation && "· Về sớm"}
                </p>
              ))}
            </>
          )}
        </div>
      ))}
    </>
  );
}
function Absence({ path, revision }: Props) {
  const { state, data } = useData<Leave>(path, revision);
  if (!data) return state;
  const slots = (rows: Slot[]) =>
    rows
      .map((x) => date(x.date) + " " + (units[x.unit] ?? x.unit))
      .join(", ") || "—";
  return (
    <>
      <p>
        {data.requests.length} đơn trong phạm vi xem · {data.effectiveSlots} ca
        nghỉ có hiệu lực trong khoảng ngày.
      </p>
      {data.requests.map((r) => (
        <div key={r.code} className="pr-box">
          <strong>
            {r.code} · v{r.version} · {leaveTypes[r.type] ?? r.type} ·{" "}
            {statuses[r.status] ?? label(r.status)}
          </strong>
          <p>Đề nghị · {slots(r.requested)}</p>
          <p>Có hiệu lực · {slots(r.effective)}</p>
        </div>
      ))}
    </>
  );
}
function Overtime({ path, revision }: Props) {
  const { state, data } = useData<Ot>(path, revision);
  if (!data) return state;
  return (
    <>
      <p>
        {data.requests.length} đơn trong phạm vi xem · {data.confirmedLines}{" "}
        dòng xác nhận hợp lệ · {data.otherLines} dòng không cộng.
      </p>
      <strong>Đã xác nhận · {duration(data.confirmedSeconds)}</strong>
      {data.requests.map((r) => (
        <div className="pr-box" key={r.code}>
          <strong>
            {r.code} · v{r.version} · {states[r.status] ?? r.status}
          </strong>
          {r.details.map((d, i) => (
            <div key={i}>
              <p>
                {date(d.date)} · Đề nghị {time(d.requestedStart)} –{" "}
                {time(d.requestedEnd)} ·{" "}
                {d.approvedStart && d.approvedEnd
                  ? "Đã duyệt " +
                    time(d.approvedStart) +
                    " – " +
                    time(d.approvedEnd)
                  : "Chưa có giờ duyệt"}
              </p>
              <p>
                {d.status && d.status + " · "}
                {d.needsReview
                  ? "Cần đối soát"
                  : duration(d.confirmedSeconds)}{" "}
                {d.confirmationVersion != null && "· v" + d.confirmationVersion}{" "}
                {d.outcome && " · Hình thức " + (types[d.outcome] ?? d.outcome)}
              </p>
            </div>
          ))}
        </div>
      ))}
    </>
  );
}
