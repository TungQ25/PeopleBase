import { DateTimeField } from "../../components/DateTimeField";
import {
  date,
  post,
  root,
  scheduleName,
  slots,
  useList,
  type Slot,
} from "./data";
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
export function Schedules({ saved }: { saved: Saved }) {
  const catalog = useList<Schedule[]>(root + "work-schedules");
  const shiftCatalog = useList<Shift[]>(root + "shifts");
  const shifts = shiftCatalog.data ?? [];
  const [query, search] = useState(""),
    [edit, set] = useState<Schedule | null>(),
    [detail, show] = useState<Schedule>();
  const term = query.trim().toLowerCase();
  const filtered = catalog.data?.filter((s) =>
    (s.code + " " + s.name).toLowerCase().includes(term),
  );
  const names = new Map(shifts.map((s) => [s.id, s.name + " · " + s.code]));
  const scheduleCount = catalog.data
    ? new Set(catalog.data.map((s) => s.code)).size
    : undefined;
  const summary = [
    { label: "Ca trong danh mục", value: shiftCatalog.data?.length },
    { label: "Lịch làm việc", value: scheduleCount },
    { label: "Nhân viên đã phân công", unavailable: true },
    { label: "Vấn đề chặn chốt công", unavailable: true },
  ];
  return (
    <>
      <div className="summary-grid ws-overview-summary">
        {summary.map(({ label, value, unavailable }) => (
          <div key={label}>
            {label}
            <strong>{value ?? "—"}</strong>
            {unavailable && <small>Chưa có số liệu tổng hợp</small>}
          </div>
        ))}
      </div>
      <div className="ws-overview">
        <div className="ws-bar">
          <h2>Danh sách lịch làm việc</h2>
          {catalog.data && shiftCatalog.data && (
            <Add click={() => set(null)}>Tạo lịch</Add>
          )}
        </div>
        {shiftCatalog.state}
        {catalog.state}
        {filtered && (
          <>
            <label>
              Tìm kiếm
              <input
                type="search"
                placeholder="Tên hoặc mã lịch"
                value={query}
                onChange={(e) => search(e.target.value)}
              />
            </label>
            <Table
              key={term}
              empty={term ? "Không tìm thấy lịch phù hợp" : "Chưa có lịch làm việc"}
              heads={[
                "Lịch làm việc",
                "Lịch tuần",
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
                      .filter((slot) => s.days.some((day) => day.slot === slot))
                      .map((slot) => slots[slot])
                      .join(" / ") || "Không có ca"}
                  </td>
                  <td>
                    v{s.revisionNo}
                    {s.availableFrom && <small>Từ {date(s.availableFrom)}</small>}
                  </td>
                  <td>
                    <button
                      className="text-button"
                      aria-label={"Xem " + scheduleName(s)}
                      onClick={() => show(s)}
                    >
                      Xem
                    </button>
                    {shiftCatalog.data && (
                      <button
                        className="text-button"
                        aria-label={"Tạo phiên bản từ " + scheduleName(s)}
                        onClick={() => set(s)}
                      >
                        Tạo phiên bản
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            />
          </>
        )}
        <p className="ws-note">
          <strong>Bảo toàn cấu hình lịch</strong>
          Lịch tuần dùng ca trong danh mục. Chủ nhật luôn là ngày nghỉ thường.
          Thay đổi lịch tạo phiên bản mới và giữ lịch sử.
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
