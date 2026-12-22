import { useState } from "react";
import { Alert } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { useData, post } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { Command } from "./Command";
import { field } from "./field";
import type { Cycle } from "./periodRules";
import type { Schedule } from "../schedules/Schedules";
import "./management.css";
export function Cycles() {
  const { can } = useAuth();
  const [creating, set] = useState(false),
    [revision, refresh] = useState(0),
    [notice, show] = useState("");
  const { data, state } = useData<Cycle[]>("/api/attendance/cycles", revision);
  const schedules = useData<Schedule[]>(
    can("attendance.manage_schedule", ["ORGANIZATION"])
      ? "/api/attendance/work-schedules"
      : null,
  );
  const [keys, rows] = useState([1]);
  return (
    <div className="am">
      <div className="panel ws-panel">
        <div className="ws-tools">
          <h2>Chu kỳ công</h2>
          <button
            className="button button-primary"
            onClick={() => {
              rows([1]);
              set(true);
            }}
          >
            Tạo chu kỳ
          </button>
        </div>
        {notice && <Alert type="success">{notice}</Alert>}
        {state}
        {schedules.state}
        {data && !data.length && <p>Chưa có chu kỳ công.</p>}
        {data?.map((c) => (
          <section key={c.id} className="am-line">
            <h3>
              {c.code} · #{c.id} · Phiên {c.revisionNo}
            </h3>
            <p>
              Ngày {c.startDay} đến{" "}
              {c.endDay ? "ngày " + c.endDay : "cuối tháng"}{" "}
              {c.endMonthOffset ? "tháng sau" : "trong tháng"} · Từ{" "}
              {date(c.effectiveFrom)}{" "}
              {c.effectiveTo && "đến trước " + date(c.effectiveTo)}
            </p>
            {c.inclusions.map((i) => (
              <span key={i.id}>
                Lịch #{i.scheduleId}{" "}
                {schedules.data?.find((s) => s.id === i.scheduleId)?.name} ·{" "}
                {date(i.effectiveFrom)}{" "}
                {i.effectiveTo ? "đến trước " + date(i.effectiveTo) : "trở đi"}
              </span>
            ))}
          </section>
        ))}
        {creating && (
          <Command
            title="Tạo chu kỳ công"
            close={() => set(false)}
            done={(s) => {
              show(s);
              refresh((n) => n + 1);
            }}
            submit={async (f, _, reason) => {
              const effectiveFrom = field(f, "from"),
                effectiveTo = field(f, "to") || null;
              const startDay = Number(field(f, "start")),
                endDay = Number(field(f, "end")) || null,
                endMonthOffset = Number(field(f, "offset"));
              if (effectiveTo && effectiveTo <= effectiveFrom)
                throw new Error("Ngày hết hiệu lực phải sau ngày bắt đầu.");
              if (!endMonthOffset && endDay && endDay < startDay)
                throw new Error(
                  "Ngày cuối cùng tháng phải từ ngày bắt đầu trở đi.",
                );
              const inclusions = keys.map((k) => ({
                scheduleId: Number(field(f, "id" + k)),
                effectiveFrom: field(f, "from" + k) || effectiveFrom,
                effectiveTo: field(f, "to" + k) || effectiveTo,
              }));
              const c = await post<Cycle>("/api/attendance/cycles", {
                code: field(f, "code"),
                effectiveFrom,
                effectiveTo,
                startDay,
                endDay,
                endMonthOffset,
                inclusions,
                reason,
              });
              return "Đã tạo chu kỳ " + c.code + " #" + c.id;
            }}
          >
            <label>
              Mã chu kỳ
              <input name="code" required maxLength={50} />
            </label>
            <label>
              Ngày bắt đầu trong tháng
              <input type="number" min="1" max="31" name="start" required />
            </label>
            <label>
              Ngày kết thúc (trống là cuối tháng)
              <input type="number" name="end" min="1" max="31" />
            </label>
            <label>
              Tháng kết thúc
              <select name="offset">
                <option value="0">Cùng tháng</option>
                <option value="1">Tháng sau</option>
              </select>
            </label>
            <label>
              Hiệu lực từ ngày tương lai
              <DateTimeField name="from" required />
            </label>
            <label>
              Đến trước ngày
              <DateTimeField name="to" />
            </label>
            <p>Bỏ trống ngày của lịch để dùng hiệu lực chu kỳ.</p>
            {keys.map((k) => (
              <fieldset key={k}>
                <label>
                  Lịch làm việc{" "}
                  {schedules.data ? (
                    <select name={"id" + k} required>
                      <option value="">Chọn lịch</option>
                      {schedules.data.map((s) => (
                        <option value={s.id} key={s.id}>
                          {s.name} · #{s.id}
                        </option>
                      ))}
                    </select>
                  ) : (
                    <input
                      type="number"
                      min="1"
                      required
                      name={"id" + k}
                      placeholder="ID lịch"
                    />
                  )}
                </label>
                <label>
                  Từ ngày
                  <DateTimeField name={"from" + k} />
                </label>
                <label>
                  Đến trước ngày
                  <DateTimeField name={"to" + k} />
                </label>
                {keys.length > 1 && (
                  <button
                    type="button"
                    className="text-button"
                    onClick={() => rows(keys.filter((x) => x !== k))}
                  >
                    Bỏ lịch
                  </button>
                )}
              </fieldset>
            ))}
            <button
              type="button"
              className="text-button"
              onClick={() => rows([...keys, Math.max(...keys) + 1])}
            >
              Thêm lịch
            </button>
          </Command>
        )}
      </div>
    </div>
  );
}
