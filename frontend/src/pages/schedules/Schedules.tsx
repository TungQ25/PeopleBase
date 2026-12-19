import {
  date,
  root,
  scheduleName,
  slots,
  useList,
  type Slot,
} from "./data";
import { useState } from "react";
import { Modal } from "../../components/Common";
import { Add, Table, type Saved } from "./common";
import { ScheduleEditor } from "./ScheduleEditor";
import type { Shift } from "./Shifts";
import { weekdays, type Day } from "./weekly";

export type Schedule = {
  id: number;
  code: string;
  name: string;
  revisionNo: number;
  availableFrom: string | null;
  days: Day[];
};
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
  const latestByCode = new Map<string, number>();
  for (const schedule of catalog.data ?? []) {
    const latest = latestByCode.get(schedule.code) ?? 0;
    latestByCode.set(schedule.code, Math.max(latest, schedule.revisionNo));
  }
  const summary = [
    { label: "Ca trong danh mục", value: shiftCatalog.data?.length },
    { label: "Lịch làm việc", value: catalog.data ? latestByCode.size : undefined },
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
                    {weekdays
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
                    {shiftCatalog.data && s.revisionNo === latestByCode.get(s.code) && (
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
            <p>
              {detail.availableFrom
                ? "Có thể phân công từ " + date(detail.availableFrom)
                : "Phiên bản ban đầu. Ngày áp dụng theo phân công."}
            </p>
            {weekdays.map((d) => (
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
        <ScheduleEditor
          schedule={edit}
          shifts={shifts}
          close={() => set(undefined)}
          saved={saved}
        />
      )}
    </>
  );
}
