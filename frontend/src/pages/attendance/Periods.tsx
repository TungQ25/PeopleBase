import { PeriodHistory } from "./PeriodHistory";
import { Closing } from "./Closing";
import { useState } from "react";
import { Alert } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { date, label, nextDate, range } from "../my-attendance/format";
import { message, useData, post } from "../my-attendance/data";
import { Command } from "./Command";
import { field } from "./field";
import {
  cycleEnd,
  reconcileDates,
  type Cycle,
  type Period,
} from "./periodRules";
const root = "/api/attendance/periods";
const today = () =>
  new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Ho_Chi_Minh" }).format(
    new Date(),
  );
export function Periods() {
  const { can } = useAuth();
  const cycles = useData<Cycle[]>(
    can("attendance.manage_cycle", ["ORGANIZATION"])
      ? "/api/attendance/cycles"
      : null,
  );
  const [query, set] = useState<{
      cycleId: number;
      from: string;
      to: string;
    }>(),
    [notice, show] = useState(""),
    [error, fail] = useState(""),
    [revision, refresh] = useState(0),
    [create, open] = useState(false),
    [status, filter] = useState("");
  const list = useData<Period[]>(
    query
      ? root +
          "?cycleId=" +
          query.cycleId +
          "&from=" +
          query.from +
          "&to=" +
          query.to
      : null,
    revision,
  );
  const cycle = cycles.data?.find((c) => c.id === query?.cycleId);
  function done(text: string) {
    filter("");
    show(text);
    refresh((n) => n + 1);
  }
  const visible = list.data?.filter((p) => !status || p.state === status);
  return (
    <div className="am">
      <div className="panel ws-panel">
        <h2>Kỳ công</h2>
        {cycles.state}
        <form
          className="ws-tools"
          onSubmit={(e) => {
            e.preventDefault();
            const f = new FormData(e.currentTarget),
              from = field(f, "from"),
              to = field(f, "to");
            try {
              range(from, to);
              set({ cycleId: Number(field(f, "cycle")), from, to });
              show("");
              fail("");
              filter("");
              refresh((n) => n + 1);
            } catch (err) {
              fail(message(err));
            }
          }}
        >
          <label>
            Chu kỳ
            {cycles.data ? (
              <select name="cycle" required>
                <option value="">Chọn chu kỳ</option>
                {cycles.data.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.code} · #{c.id}
                  </option>
                ))}
              </select>
            ) : (
              <input
                type="number"
                name="cycle"
                min="1"
                required
                placeholder="ID chu kỳ"
              />
            )}
          </label>
          <label>
            Từ ngày
            <DateTimeField
              name="from"
              defaultValue={nextDate(today(), -30)}
              required
            />
          </label>
          <label>
            Đến ngày
            <DateTimeField name="to" defaultValue={today()} required />
          </label>
          <button className="button button-primary">Tra cứu kỳ</button>
        </form>
        {error && <Alert>{error}</Alert>}
        {notice && (
          <Alert type="success" onClose={() => show("")}>
            {notice}
          </Alert>
        )}
        {query && (
          <>
            <div className="ws-tools">
              <strong>
                {cycle?.code} #{query.cycleId} · {date(query.from)} –{" "}
                {date(query.to)}
              </strong>
              <label>
                Trạng thái
                <select value={status} onChange={(e) => filter(e.target.value)}>
                  <option value="">Tất cả</option>
                  {["OPEN", "REVIEWING", "FINALIZED", "REOPENED"].map((v) => (
                    <option key={v} value={v}>
                      {label(v)}
                    </option>
                  ))}
                </select>
              </label>
              {can("attendance.manage_period", nonSelfScopes) && (
                <button
                  className="button button-secondary"
                  onClick={() => open(true)}
                >
                  Tạo kỳ
                </button>
              )}
              <button
                className="text-button"
                onClick={() => refresh((n) => n + 1)}
              >
                Tải lại kỳ
              </button>
            </div>
            {list.state}
            {visible && !visible.length && <p>Không có kỳ công phù hợp.</p>}
            {visible?.map((p) => (
              <PeriodCard key={p.id + "-" + revision} p={p} done={done} />
            ))}
            {create && (
              <Command
                title={"Tạo kỳ · " + (cycle?.code ?? "#" + query.cycleId)}
                close={() => open(false)}
                done={done}
                submit={async (f, _, reason) => {
                  const startDate = field(f, "start");
                  if (cycle) cycleEnd(cycle, startDate);
                  const r = await post<Period & { employeeCount: number }>(
                    root,
                    { cycleId: query.cycleId, startDate, reason },
                  );
                  filter("");
                  return (
                    "Đã tạo kỳ #" +
                    r.id +
                    " · " +
                    date(r.startDate) +
                    " – " +
                    date(r.endDate) +
                    " · " +
                    r.employeeCount +
                    " nhân viên."
                  );
                }}
              >
                {cycle && (
                  <p>
                    Bắt đầu ngày {cycle.startDay} hằng tháng. Máy chủ xác định
                    ngày cuối theo chu kỳ.
                  </p>
                )}
                <label>
                  Ngày đầu kỳ
                  <DateTimeField name="start" required />
                </label>
              </Command>
            )}
          </>
        )}
      </div>
    </div>
  );
}
export type PeriodProps = { p: Period; done: (s: string) => void };
function PeriodCard({ p, done }: PeriodProps) {
  const { can } = useAuth();
  const [recalc, set] = useState(false);
  return (
    <section className="am-line">
      <h3>
        Kỳ #{p.id} · {date(p.startDate)} – {date(p.endDate)}
      </h3>
      <p>
        {label(p.state)}{" "}
        {p.currentFinalizedVersionNo &&
          "· Bản đã chốt " + p.currentFinalizedVersionNo}
      </p>
      <div className="ws-tools">
        {p.state !== "FINALIZED" &&
          can("attendance.calculate", nonSelfScopes) && (
            <button
              disabled={p.startDate > today()}
              className="button button-secondary"
              onClick={() => set(true)}
            >
              Tính lại
            </button>
          )}
      </div>
      {p.state !== "FINALIZED" && <Closing p={p} done={done} />}
      <PeriodHistory p={p} done={done} />
      {recalc && (
        <Command
          title={"Tính lại kỳ #" + p.id}
          close={() => set(false)}
          done={done}
          submit={async (f, requestKey, reason) => {
            const dates = reconcileDates(
              p,
              field(f, "from"),
              field(f, "last"),
              today(),
            );
            const result = await post<{
              taskCount: number;
              employeeCount: number;
            }>(root + "/" + p.id + "/reconcile", {
              ...dates,
              reason,
              requestKey,
              expectedVersion: p.version,
            });
            return (
              "Đã xếp hàng " +
              result.taskCount +
              " tác vụ cho " +
              result.employeeCount +
              " nhân viên. Kiểm tra kết quả sau khi xử lý."
            );
          }}
        >
          <p>
            Tính lại toàn bộ nhân viên thuộc kỳ trong khoảng đã chọn. Chỉ dùng
            khi cần đối soát diện rộng.
          </p>
          <label>
            Từ ngày
            <DateTimeField name="from" defaultValue={p.startDate} required />
          </label>
          <label>
            Đến hết ngày
            <DateTimeField
              name="last"
              defaultValue={p.endDate > today() ? today() : p.endDate}
              required
            />
          </label>
        </Command>
      )}
    </section>
  );
}
