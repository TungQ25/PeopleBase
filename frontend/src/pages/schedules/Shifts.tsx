import { useState } from "react";
import { Modal } from "../../components/Common";
import { date, Table, Identity, Add, Editor, post, type Saved } from "./common";
export const slots = { MORNING_SHIFT: "Sáng", AFTERNOON_SHIFT: "Chiều" };
export type Slot = keyof typeof slots;
const times = {
  startTime: "Bắt đầu ca",
  endTime: "Kết thúc ca",
  checkinFrom: "Nhận giờ vào từ",
  checkinTo: "Nhận giờ vào đến",
  checkoutFrom: "Nhận giờ ra từ",
  checkoutTo: "Nhận giờ ra đến",
};
type Revision = Record<keyof typeof times, string> & {
  id: number;
  revisionNo: number;
  effectiveFrom: string;
  effectiveTo: string | null;
  lateGraceMinutes: number;
  earlyGraceMinutes: number;
};
export type Shift = {
  id: number;
  code: string;
  name: string;
  slot: Slot;
  revisions: Revision[];
};
const latest = (s: Shift) =>
  s.revisions.reduce((a, b) => (a.revisionNo > b.revisionNo ? a : b));
const range = (a: string, b: string) => a.slice(0, 5) + " – " + b.slice(0, 5);
export function Shifts({ items, saved }: { items: Shift[]; saved: Saved }) {
  const [query, search] = useState(""),
    [slot, filter] = useState(""),
    [edit, set] = useState<Shift | null>(),
    [detail, show] = useState<Shift>();
  const prev = edit && latest(edit);
  const matches = items.filter(
    (s) =>
      (!slot || s.slot === slot) &&
      (s.code + " " + s.name)
        .toLowerCase()
        .includes(query.trim().toLowerCase()),
  );
  return (
    <>
      <div className="ws-bar">
        <h2>Danh mục ca</h2>
        <Add click={() => set(null)}>Tạo ca</Add>
      </div>
      <div className="ws-tools">
        <label>
          Tìm ca
          <input
            type="search"
            placeholder="Tên hoặc mã ca"
            value={query}
            onChange={(e) => search(e.target.value)}
          />
        </label>
        <label>
          Buổi
          <select value={slot} onChange={(e) => filter(e.target.value)}>
            <option value="">Tất cả</option>
            {Object.entries(slots).map(([id, label]) => (
              <option key={id} value={id}>
                {label}
              </option>
            ))}
          </select>
        </label>
      </div>
      <Table
        key={query + slot}
        heads={[
          "Ca làm việc",
          "Buổi",
          "Giờ ca mới nhất",
          "Hiệu lực",
          "Thao tác",
        ]}
        rows={matches.map((s) => {
          const r = latest(s);
          return (
            <tr key={s.id}>
              <td>
                <strong>{s.name}</strong>
                <small>
                  {s.code} · v{r.revisionNo}
                </small>
              </td>
              <td>
                <span className="ws-pill">{slots[s.slot]}</span>
              </td>
              <td>{range(r.startTime, r.endTime)}</td>
              <td>
                {date(r.effectiveFrom)}
                <small>
                  {r.effectiveTo
                    ? "Đến trước " + date(r.effectiveTo)
                    : "Không giới hạn"}
                </small>
              </td>
              <td>
                <button className="text-button" onClick={() => show(s)}>
                  Chi tiết
                </button>{" "}
                <button className="text-button" onClick={() => set(s)}>
                  Phiên bản mới
                </button>
              </td>
            </tr>
          );
        })}
      />
      {detail && (
        <Modal
          containerClassName="ws-dialog"
          title={detail.name + " · " + detail.code}
          onClose={() => show(undefined)}
        >
          <div className="ws-stack">
            {detail.revisions.map((r) => (
              <section key={r.id}>
                <strong>
                  v{r.revisionNo} · {range(r.startTime, r.endTime)}
                </strong>
                <p>
                  Từ {date(r.effectiveFrom)}{" "}
                  {r.effectiveTo && " đến trước " + date(r.effectiveTo)}
                </p>
                Vào {range(r.checkinFrom, r.checkinTo)} · Ra{" "}
                {range(r.checkoutFrom, r.checkoutTo)}
                <p>
                  Cho phép đi muộn {r.lateGraceMinutes} phút · Về sớm{" "}
                  {r.earlyGraceMinutes} phút
                </p>
              </section>
            ))}
          </div>
        </Modal>
      )}
      {edit !== undefined && (
        <Editor
          title={edit ? "Phiên bản ca mới" : "Tạo ca làm việc"}
          close={() => set(undefined)}
          save={async (v) => {
            const definition = {
              ...v,
              slot: edit?.slot ?? v.slot,
              effectiveTo: v.effectiveTo || null,
              lateGraceMinutes: Number(v.lateGraceMinutes),
              earlyGraceMinutes: Number(v.earlyGraceMinutes),
            };
            if (
              v.startTime >= v.endTime ||
              v.checkinFrom > v.startTime ||
              v.checkinTo < v.startTime ||
              v.checkoutFrom > v.endTime ||
              v.checkoutTo < v.endTime ||
              v.checkinFrom >= v.checkinTo ||
              v.checkoutFrom >= v.checkoutTo
            )
              throw Error(
                "Kiểm tra giờ ca và khoảng nhận giờ vào, ra tương ứng.",
              );
            await post(
              edit ? "shifts/" + edit.id + "/revisions" : "shifts",
              prev ? { expectedRevisionId: prev.id, definition } : definition,
            );
            saved("Đã lưu ca " + v.name);
          }}
        >
          {edit ? (
            <>
              <strong className="wide">
                {edit.name} · {edit.code} · {slots[edit.slot]}
              </strong>
              <input type="hidden" name="name" value={edit.name} />
              <input type="hidden" name="code" value={edit.code} />
            </>
          ) : (
            <>
              <Identity />
              <label className="wide">
                Buổi
                <select name="slot">
                  {Object.entries(slots).map(([id, label]) => (
                    <option key={id} value={id}>
                      {label}
                    </option>
                  ))}
                </select>
              </label>
            </>
          )}
          <label>
            Hiệu lực từ
            <input required type="date" name="effectiveFrom" />
          </label>
          <label>
            Đến trước ngày (tùy chọn)
            <input
              type="date"
              name="effectiveTo"
              defaultValue={prev?.effectiveTo ?? ""}
            />
          </label>
          {(Object.keys(times) as (keyof typeof times)[]).map((k) => (
            <label key={k}>
              {times[k]}
              <input name={k} type="time" required defaultValue={prev?.[k]} />
            </label>
          ))}
          <label>
            Đi muộn cho phép (phút)
            <input
              required
              type="number"
              min="0"
              max="1439"
              name="lateGraceMinutes"
              defaultValue={prev?.lateGraceMinutes ?? 0}
            />
          </label>
          <label>
            Về sớm cho phép (phút)
            <input
              required
              type="number"
              min="0"
              max="1439"
              name="earlyGraceMinutes"
              defaultValue={prev?.earlyGraceMinutes ?? 0}
            />
          </label>
        </Editor>
      )}
    </>
  );
}
