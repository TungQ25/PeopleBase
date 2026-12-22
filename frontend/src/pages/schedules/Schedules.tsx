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
  const names = new Map(shifts.map((s) => [s.id, s.name + " · " + s.code]));
  const count = (slot: Slot) => shifts.filter((s) => s.slot === slot).length;
  return (
    <>
      <div className="summary-grid">
        {[
          ["Tổng số ca", shifts.length],
          ["Ca sáng", count("MORNING_SHIFT")],
          ["Ca chiều", count("AFTERNOON_SHIFT")],
          ["Phiên bản lịch", items.length],
        ].map(([label, n]) => (
          <div key={label}>
            {label}
            <strong>{n}</strong>
          </div>
        ))}
      </div>
      <div className="panel ws-panel">
        <div className="ws-bar">
          <h2>Lịch tuần</h2>
          <Add click={() => set(null)}>Tạo lịch</Add>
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
            "Số ca / tuần",
            "Dùng từ",
            "Thao tác",
          ]}
          rows={filtered.map((s) => (
            <tr key={s.id}>
              <td>
                <strong>{s.name}</strong>
                <small>
                  {s.code} · v{s.revisionNo} · ID {s.id}
                </small>
              </td>
              <td>
                {week
                  .filter((d) => s.days.some((a) => a.weekday === d))
                  .map((d) => "T" + (d + 1))
                  .join(" · ") || "Nghỉ cả tuần"}
              </td>
              <td>{s.days.length}</td>
              <td>{s.availableFrom ? date(s.availableFrom) : "—"}</td>
              <td>
                <button className="text-button" onClick={() => show(s)}>
                  Chi tiết
                </button>
                <button className="text-button" onClick={() => set(s)}>
                  Phiên bản mới
                </button>
              </td>
            </tr>
          ))}
        />
        <p className="ws-note">
          Chủ nhật nghỉ cố định. Khi đổi lịch, hãy kiểm tra phiên bản đã phân
          công cho nhân viên.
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
          title={edit ? "Phiên bản mới · " + edit.code : "Tạo lịch tuần"}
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
          {edit ? (
            <label>
              Hiệu lực từ
              <DateTimeField kind="date" required name="effectiveFrom" />
            </label>
          ) : (
            <label>
              Mã lịch
              <input name="code" required maxLength={50} />
            </label>
          )}
          <label>
            Tên lịch
            <input
              name="name"
              required
              defaultValue={edit?.name}
              maxLength={150}
            />
          </label>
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
          <small className="wide">
            Chủ nhật luôn nghỉ. Nếu chưa có ca, hãy tạo ở thẻ Ca làm việc.
          </small>
        </Editor>
      )}
    </>
  );
}
