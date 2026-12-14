import { CreationHistory, type Creation } from "./common";
import { validateShift } from "./dates";
import { DateTimeField } from "../../components/DateTimeField";
import { slots, type Slot, date, post } from "./data";
import { useState } from "react";
import { Modal } from "../../components/Common";
import { Table, Identity, Add, Editor, type Saved } from "./common";

const times = {
  startTime: "Bắt đầu ca",
  endTime: "Kết thúc ca",
  checkinFrom: "Nhận giờ vào từ",
  checkinTo: "Nhận giờ vào đến",
  checkoutFrom: "Nhận giờ ra từ",
  checkoutTo: "Nhận giờ ra đến",
};
type Revision = Creation &
  Record<keyof typeof times, string> & {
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
          "Bắt đầu / kết thúc",
          "Nhận giờ vào",
          "Nhận giờ ra",
          "Cho phép (phút)",
          "Thao tác",
        ]}
        rows={matches.map((s) => {
          const r = latest(s);
          return (
            <tr key={s.id}>
              <td>
                <strong>{s.name}</strong>
                <small>
                  {s.code} · {slots[s.slot]} · v{r.revisionNo}
                </small>
              </td>
              <td>
                {range(r.startTime, r.endTime)}
                <small>
                  Từ {date(r.effectiveFrom)}
                  {r.effectiveTo && " đến trước " + date(r.effectiveTo)}
                </small>
              </td>
              <td>{range(r.checkinFrom, r.checkinTo)}</td>
              <td>{range(r.checkoutFrom, r.checkoutTo)}</td>
              <td>
                Muộn {r.lateGraceMinutes} · Sớm {r.earlyGraceMinutes}
              </td>
              <td>
                <button className="text-button" onClick={() => show(s)}>
                  Chi tiết
                </button>{" "}
                <button className="text-button" onClick={() => set(s)}>
                  Chỉnh sửa
                </button>
              </td>
            </tr>
          );
        })}
      />
      <p className="ws-note">
        <strong>Khoảng nhận giờ và thời gian cho phép</strong>Khoảng nhận giờ
        giúp xác định lượt chấm thuộc ca nào. Số phút cho phép dùng để xét vi
        phạm, không làm thay đổi giờ thực tế.
      </p>
      <figure className="ws-late-example">
        <dl>
          <div>
            <dt>Giờ vào thực tế</dt>
            <dd>08:49</dd>
          </div>
          <div>
            <dt>Giờ bắt đầu ca</dt>
            <dd>08:30</dd>
          </div>
          <div>
            <dt>Số phút đi muộn thực tế</dt>
            <dd>19 phút</dd>
          </div>
        </dl>
        <figcaption>
          Ví dụ minh họa cách tính thời gian đi muộn, không phải dữ liệu chấm
          công thực tế.
        </figcaption>
      </figure>
      <CreationHistory
        entries={matches.flatMap((s) =>
          s.revisions.map((r) => ({
            ...r,
            title: s.name + " · v" + r.revisionNo,
          })),
        )}
      />
      {detail && (
        <Modal
          containerClassName="ws-dialog"
          title={detail.name + " · " + detail.code}
          onClose={() => show(undefined)}
        >
          <div className="ws-stack">
            <h3>Lịch sử phiên bản ca</h3>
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
          submit={edit ? "Lưu thay đổi" : "Lưu ca"}
          hint={
            <>
              <strong>Bảo toàn lịch sử</strong>
              {edit &&
                "Thay đổi sẽ tạo phiên bản mới từ ngày hiệu lực đã chọn. Lịch sử trước đó được giữ nguyên. "}
              Không thay đổi hồi tố ca đã bắt đầu hoặc kết thúc. Nhập giờ 24h và
              kiểm tra khoảng nhận giờ của từng ca.
            </>
          }
          title={edit ? "Chỉnh sửa ca làm việc" : "Tạo ca làm việc"}
          close={() => set(undefined)}
          save={async (v) => {
            const definition = {
              ...v,
              slot: edit?.slot ?? v.slot,
              effectiveTo: v.effectiveTo || null,
              lateGraceMinutes: Number(v.lateGraceMinutes),
              earlyGraceMinutes: Number(v.earlyGraceMinutes),
            };
            validateShift(v);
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
          {(Object.keys(times) as (keyof typeof times)[]).map((k) => (
            <label key={k}>
              {times[k]}
              <DateTimeField
                name={k}
                kind="time"
                required
                defaultValue={prev?.[k]}
              />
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
          <label>
            Hiệu lực từ
            <DateTimeField required kind="date" name="effectiveFrom" />
          </label>
          <label>
            Đến trước ngày (tùy chọn)
            <DateTimeField
              kind="date"
              name="effectiveTo"
              defaultValue={prev?.effectiveTo ?? ""}
            />
          </label>
        </Editor>
      )}
    </>
  );
}
