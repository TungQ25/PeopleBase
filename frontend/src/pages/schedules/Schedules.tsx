import { DateTimeField } from "../../components/DateTimeField";
import { scheduleName, post, date, slots, type Slot } from "./data";
import { useState } from "react";
import { Modal } from "../../components/Common";
import { Add, Table, Editor, type Saved } from "./common";

import { type Shift } from "./Shifts";

type Day = { weekday: number; slot: Slot; shiftId: number };
export type Schedule = {
  id: number;
  code: string;
  name: string;
  revisionNo: number;
  availableFrom: string | null;
  days: Day[];
};
const week = [1, 2, 3, 4, 5, 6];
const halves = Object.keys(slots) as Slot[];
export function Schedules({
  items,
  shifts,
  saved,
}: {
  items: Schedule[];
  shifts: Shift[];
  saved: Saved;
}) {
  const [query, search] = useState(""),
    [edit, set] = useState<Schedule | null>(),
    [detail, show] = useState<Schedule>();
  const filtered = items.filter((s) =>
    (s.code + " " + s.name).toLowerCase().includes(query.trim().toLowerCase()),
  );
  const latest = new Map(
    shifts.map((s) => [
      s.id,
      s.revisions.reduce((a, b) => (a.revisionNo > b.revisionNo ? a : b)),
    ]),
  );
  const names = new Map(
    shifts.map((s) => {
      const r = latest.get(s.id);
      return [
        s.id,
        (r
          ? r.startTime.slice(0, 5) + "–" + r.endTime.slice(0, 5) + " · "
          : "") +
          s.code +
          " · " +
          s.name,
      ];
    }),
  );
  const [pattern, update] = useState<Day[]>([]);
  const minutes = (value: string) =>
    Number(value.slice(0, 2)) * 60 + Number(value.slice(3, 5));
  const daily = week.map((weekday) =>
    pattern
      .filter((d) => d.weekday === weekday)
      .reduce((n, d) => {
        const r = latest.get(d.shiftId);
        return r ? n + minutes(r.endTime) - minutes(r.startTime) : NaN;
      }, 0),
  );
  const total = daily.reduce((n, m) => n + m, 0);
  const durations = [...new Set(daily.filter((n) => n > 0))].sort(
    (a, b) => a - b,
  );
  const duration = (n: number) =>
    Math.floor(n / 60) + " giờ" + (n % 60 ? " " + (n % 60) + " phút" : "");
  return (
    <>
      <div className="ws-stats">
        {[
          ["Tổng số ca", shifts.length],
          ["Lịch làm việc", new Set(items.map((s) => s.code)).size],
          ["Nhân viên đã phân công", "—"],
          ["Vấn đề chặn", "—"],
        ].map(([label, n]) => (
          <div key={label}>
            {label}
            <strong>{n}</strong>
            {n === "—" && <small>Chưa có số liệu tổng hợp</small>}
          </div>
        ))}
      </div>
      <div className="panel ws-panel">
        <div className="ws-bar">
          <h2>Lịch tuần</h2>
          <Add
            click={() => {
              update([]);
              set(null);
            }}
          >
            Tạo lịch
          </Add>
        </div>
        <label>
          Tìm lịch
          <input
            type="search"
            placeholder="Tên hoặc mã lịch"
            value={query}
            onChange={(e) => search(e.target.value)}
          />
        </label>
        <Table
          key={query}
          heads={[
            "Lịch làm việc",
            "Ngày có ca",
            "Ca làm việc",
            "Phiên bản",
            "Thao tác",
          ]}
          rows={filtered.map((s) => (
            <tr key={s.id}>
              <td>
                <strong>{s.name}</strong>
                <small>{s.code}</small>
              </td>
              <td>
                {week
                  .filter((d) => s.days.some((a) => a.weekday === d))
                  .map((d) => "T" + (d + 1))
                  .join(" · ") || "Nghỉ cả tuần"}
              </td>
              <td>
                {halves
                  .filter((slot) => s.days.some((d) => d.slot === slot))
                  .map((slot) => slots[slot])
                  .join(" / ") || "—"}
              </td>
              <td>
                v{s.revisionNo}
                <small>
                  {s.availableFrom && "Từ " + date(s.availableFrom)}
                </small>
              </td>
              <td>
                <button className="text-button" onClick={() => show(s)}>
                  Chi tiết
                </button>
                <button
                  className="text-button"
                  onClick={() => {
                    update(s.days);
                    set(s);
                  }}
                >
                  Chỉnh sửa
                </button>
              </td>
            </tr>
          ))}
        />
        <p className="ws-note">
          <strong>Quy tắc lịch tuần</strong> Lịch tuần sử dụng ca trong danh
          mục. Chủ nhật nghỉ cố định. Khi đổi lịch, hãy kiểm tra phiên bản đã
          phân công cho nhân viên.
        </p>
      </div>
      {detail && (
        <Modal
          title={scheduleName(detail)}
          containerClassName="ws-dialog"
          onClose={() => show(undefined)}
        >
          <div className="ws-stack">
            {week.map((d) => (
              <div className="ws-week" key={d}>
                <strong>Thứ {d + 1}</strong>
                {halves.map((slot) => {
                  const day = detail.days.find(
                    (v) => v.weekday === d && v.slot === slot,
                  );
                  return (
                    <span key={slot}>
                      <small>{slots[slot]}</small>
                      {day
                        ? (names.get(day.shiftId) ?? "#" + day.shiftId)
                        : "Nghỉ"}
                    </span>
                  );
                })}
              </div>
            ))}
            <strong>Chủ nhật · Nghỉ</strong>
          </div>
        </Modal>
      )}
      {edit !== undefined && (
        <Editor
          hint={
            <>
              <strong>Quy tắc lịch tuần</strong>Chọn ca từ danh mục. Chủ nhật
              luôn nghỉ.{" "}
              {edit &&
                "Thay đổi sẽ tạo phiên bản mới từ ngày hiệu lực đã chọn. Lịch sử phân công trước đó được giữ nguyên."}
            </>
          }
          submit={edit ? "Lưu thay đổi" : "Lưu lịch"}
          title={edit ? "Chỉnh sửa lịch làm việc" : "Tạo lịch tuần"}
          close={() => set(undefined)}
          save={async (v) => {
            const days: Day[] = [];
            for (const weekday of week)
              for (const slot of halves) {
                const shiftId = Number(v[weekday + slot]);
                if (shiftId) days.push({ weekday, slot, shiftId });
              }
            const body = { name: v.name, reason: v.reason, days };
            await post(
              edit
                ? "work-schedules/" + edit.id + "/revisions"
                : "work-schedules",
              edit
                ? { ...body, effectiveFrom: v.effectiveFrom }
                : { ...body, code: v.code },
            );
            saved("Đã lưu lịch " + v.name);
          }}
        >
          <label>
            Tên lịch
            <input
              name="name"
              required
              defaultValue={edit?.name}
              maxLength={150}
            />
          </label>
          <label>
            Mã lịch
            <input
              name="code"
              required
              maxLength={50}
              defaultValue={edit?.code}
              readOnly={!!edit}
            />
          </label>
          <h3 className="wide">Lịch tuần cố định</h3>{" "}
          <div className="wide ws-week">
            <span>Ngày</span>
            <strong>Sáng</strong>
            <strong>Chiều</strong>
          </div>
          {week.map((d) => (
            <div className="wide ws-week" key={d}>
              <strong>Thứ {d + 1}</strong>
              {halves.map((slot) => (
                <select
                  aria-label={slots[slot] + " thứ " + (d + 1)}
                  onChange={(e) => {
                    const shiftId = Number(e.target.value);
                    update((old) => [
                      ...old.filter(
                        (item) => item.weekday !== d || item.slot !== slot,
                      ),
                      ...(shiftId ? [{ weekday: d, slot, shiftId }] : []),
                    ]);
                  }}
                  name={d + slot}
                  key={slot}
                  defaultValue={
                    edit?.days.find((v) => v.weekday === d && v.slot === slot)
                      ?.shiftId ?? ""
                  }
                >
                  <option value="">Nghỉ</option>
                  {shifts
                    .filter((s) => s.slot === slot)
                    .map((s) => (
                      <option key={s.id} value={s.id}>
                        {names.get(s.id)}
                      </option>
                    ))}
                </select>
              ))}
            </div>
          ))}
          <div className="wide ws-week">
            <strong>Chủ nhật</strong>
            <span>Nghỉ cố định</span>
            <span>Nghỉ cố định</span>
          </div>
          <small className="wide">
            Theo phiên bản ca mới nhất ·{" "}
            {Number.isFinite(total) ? (
              <>
                Ngày làm việc: {durations.map(duration).join(" / ") || "—"} · Cả
                tuần: {duration(total)}
              </>
            ) : (
              "Chưa đủ dữ liệu để tính giờ."
            )}
          </small>
          {edit && (
            <label className="wide">
              Hiệu lực từ
              <DateTimeField kind="date" required name="effectiveFrom" />
            </label>
          )}
        </Editor>
      )}
    </>
  );
}
