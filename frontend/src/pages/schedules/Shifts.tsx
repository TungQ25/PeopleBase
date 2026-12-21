import { useState } from "react";
import { Modal } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { timestamp } from "../../utils/localDateTime";
import { Add, Editor, Table, type Saved } from "./common";
import { date, post, root, scheduleName, slots, useList, type Slot } from "./data";
import { validateShift } from "./dates";
import type { Schedule } from "./Schedules";
import { firstWorkHoursConflict, type DatedInterval } from "./weekly";

type ShiftRevision = {
  id: number;
  revisionNo: number;
  effectiveFrom: string;
  effectiveTo: string | null;
  startTime: string;
  endTime: string;
  checkinFrom: string;
  checkinTo: string;
  checkoutFrom: string;
  checkoutTo: string;
  lateGraceMinutes: number;
  earlyGraceMinutes: number;
  createdById: number | null;
  createdAt: string | null;
};

export type Shift = {
  id: number;
  code: string;
  name: string;
  slot: Slot;
  revisions: ShiftRevision[];
};

type EditTarget = { shift: Shift; revision: ShiftRevision };

const range = (from: string, to: string) =>
  from.slice(0, 5) + " – " + to.slice(0, 5);

const effectiveRange = (revision: ShiftRevision) =>
  "Từ " +
  date(revision.effectiveFrom) +
  (revision.effectiveTo ? " đến trước " + date(revision.effectiveTo) : "");

const creator = (revision: ShiftRevision) =>
  revision.createdById == null ? "—" : "Tài khoản #" + revision.createdById;

export function Shifts({ items, saved }: { items: Shift[]; saved: Saved }) {
  const [query, search] = useState("");
  const [slot, filter] = useState("");
  const [edit, setEdit] = useState<EditTarget | null>();
  const [detail, show] = useState<Shift>();
  const term = query.trim().toLowerCase();
  const matches = items.filter(
    (shift) =>
      (!slot || shift.slot === slot) &&
      (shift.code + " " + shift.name).toLowerCase().includes(term),
  );
  const history = matches
    .flatMap((shift) => shift.revisions.map((revision) => ({ shift, revision })))
    .sort(
      (a, b) =>
        (Date.parse(b.revision.createdAt ?? "") || 0) -
          (Date.parse(a.revision.createdAt ?? "") || 0) ||
        b.revision.id - a.revision.id,
    );

  return (
    <>
      <div className="ws-bar">
        <h2>Danh mục ca</h2>
        <Add click={() => setEdit(null)}>Tạo ca</Add>
      </div>
      <div className="ws-tools">
        <label>
          Tìm kiếm
          <input
            type="search"
            placeholder="Tên hoặc mã ca"
            value={query}
            onChange={(event) => search(event.target.value)}
          />
        </label>
        <label>
          Buổi
          <select value={slot} onChange={(event) => filter(event.target.value)}>
            <option value="">Tất cả các buổi</option>
            {Object.entries(slots).map(([id, label]) => (
              <option key={id} value={id}>
                {label}
              </option>
            ))}
          </select>
        </label>
      </div>
      <Table
        key={JSON.stringify([term, slot])}
        label="Danh mục ca làm việc"
        empty={term || slot ? "Không tìm thấy ca phù hợp" : "Chưa có ca làm việc"}
        heads={[
          "Ca làm việc",
          "Bắt đầu / Kết thúc",
          "Cửa sổ nhận giờ vào",
          "Cửa sổ nhận giờ ra",
          "Cho phép (phút)",
          "Thao tác",
        ]}
        rows={matches.map((shift) => {
          const revision = shift.revisions.at(-1);
          const label = shift.name + " · " + shift.code;
          return (
            <tr key={shift.id}>
              <td>
                <strong>{shift.name}</strong>
                <small>
                  {shift.code} · {slots[shift.slot]}
                  {revision && " · v" + revision.revisionNo}
                </small>
              </td>
              <td>
                {revision
                  ? range(revision.startTime, revision.endTime)
                  : "Chưa có phiên bản"}
                {revision && <small>{effectiveRange(revision)}</small>}
              </td>
              <td>{revision ? range(revision.checkinFrom, revision.checkinTo) : "—"}</td>
              <td>{revision ? range(revision.checkoutFrom, revision.checkoutTo) : "—"}</td>
              <td>
                {revision
                  ? "Muộn " + revision.lateGraceMinutes + " · Sớm " + revision.earlyGraceMinutes
                  : "—"}
              </td>
              <td>
                <button
                  className="text-button"
                  aria-label={"Xem " + label}
                  onClick={() => show(shift)}
                >
                  Xem
                </button>
                {revision && (
                  <button
                    className="text-button"
                    aria-label={"Chỉnh sửa " + label}
                    onClick={() => setEdit({ shift, revision })}
                  >
                    Chỉnh sửa
                  </button>
                )}
              </td>
            </tr>
          );
        })}
      />
      <p className="ws-note">
        <strong>Cửa sổ nhận diện và số phút cho phép</strong>
        Cửa sổ xác định lượt chấm công thuộc ca nào. Hai ca cùng áp dụng không
        được trùng cửa sổ cho cùng loại lượt chấm. Số phút cho phép dùng để xét
        vi phạm và giữ nguyên số phút lệch thực tế.
      </p>
      <figure className="ws-shift-example">
        <figcaption>Ví dụ tính số phút đi muộn</figcaption>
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
            <dt>Đi muộn thực tế</dt>
            <dd>19 phút</dd>
          </div>
        </dl>
      </figure>
      <section className="panel ws-panel" aria-labelledby="ws-shift-history">
        <h2 id="ws-shift-history">Lịch sử phiên bản ca</h2>
        <Table
          key={JSON.stringify([term, slot])}
          label="Bảng lịch sử phiên bản ca"
          empty="Chưa có phiên bản phù hợp"
          heads={["Ca làm việc", "Phiên bản", "Hiệu lực", "Thời điểm lưu", "Người lưu"]}
          rows={history.map(({ shift, revision }) => (
            <tr key={revision.id}>
              <td>
                {shift.name}
                <small>{shift.code}</small>
              </td>
              <td>v{revision.revisionNo}</td>
              <td>{effectiveRange(revision)}</td>
              <td>{revision.createdAt ? timestamp(revision.createdAt) : "—"}</td>
              <td>{creator(revision)}</td>
            </tr>
          ))}
        />
      </section>
      {detail && (
        <Modal
          containerClassName="ws-dialog"
          title={detail.name + " · " + detail.code}
          onClose={() => show(undefined)}
        >
          <div className="ws-stack">
            <h3>Lịch sử phiên bản ca</h3>
            {!detail.revisions.length && <p>Chưa có phiên bản cấu hình.</p>}
            {detail.revisions.slice().reverse().map((revision) => (
              <section key={revision.id}>
                <strong>
                  v{revision.revisionNo} · {range(revision.startTime, revision.endTime)}
                </strong>
                <p>{effectiveRange(revision)}</p>
                <p>Nhận giờ vào {range(revision.checkinFrom, revision.checkinTo)}</p>
                <p>Nhận giờ ra {range(revision.checkoutFrom, revision.checkoutTo)}</p>
                <p>
                  Cho phép đi muộn {revision.lateGraceMinutes} phút · Về sớm{" "}
                  {revision.earlyGraceMinutes} phút
                </p>
                <small>
                  {creator(revision)}
                  {revision.createdAt && " · " + timestamp(revision.createdAt)}
                </small>
              </section>
            ))}
          </div>
        </Modal>
      )}
      {edit !== undefined && (
        <ShiftEditor edit={edit} shifts={items} close={() => setEdit(undefined)} saved={saved} />
      )}
    </>
  );
}

function ShiftEditor({
  edit,
  shifts,
  close,
  saved,
}: {
  edit: EditTarget | null;
  shifts: Shift[];
  close: () => void;
  saved: Saved;
}) {
  const previous = edit?.revision;
  const schedules = useList<Schedule[]>(edit ? root + "work-schedules" : null);
  return (
    <Editor
      title={edit ? "Chỉnh sửa ca làm việc" : "Tạo ca làm việc"}
      submit={edit ? "Lưu phiên bản mới" : "Lưu ca"}
      close={close}
      disabled={!!edit && !schedules.data}
      hint={
        <>
          <strong>Bảo toàn lịch sử. </strong>
          Khi chỉnh sửa, phiên bản mới có hiệu lực từ ngày đã chọn. Ca đã bắt
          đầu hoặc đã kết thúc cần được xử lý qua luồng hiệu chỉnh.
        </>
      }
      save={async (values) => {
        validateShift(values);
        const definition = {
          ...values,
          slot: edit?.shift.slot ?? values.slot,
          effectiveTo: values.effectiveTo || null,
          lateGraceMinutes: Number(values.lateGraceMinutes),
          earlyGraceMinutes: Number(values.earlyGraceMinutes),
        };
        if (edit) {
          const revisions = new Map<number, readonly DatedInterval[]>(
            shifts.map((shift) => [shift.id, shift.revisions]),
          );
          revisions.set(edit.shift.id, [{
            startTime: values.startTime,
            endTime: values.endTime,
            effectiveFrom: values.effectiveFrom,
            effectiveTo: definition.effectiveTo,
          }]);
          for (const schedule of schedules.data ?? []) {
            if (!schedule.days.some((day) => day.shiftId === edit.shift.id)) continue;
            const conflict = firstWorkHoursConflict(schedule.days, revisions, schedule.availableFrom);
            if (conflict) {
              throw Error(
                "Lịch " + scheduleName(schedule) + " · Thứ " + (conflict.weekday + 1) +
                " (" + date(conflict.workDate) + "): Ca sáng phải kết thúc trước hoặc đúng lúc bắt đầu ca chiều.",
              );
            }
          }
        }
        await post(
          edit ? "shifts/" + edit.shift.id + "/revisions" : "shifts",
          edit ? { expectedRevisionId: edit.revision.id, definition } : definition,
        );
        saved("Đã lưu ca " + values.name);
      }}
    >
      {schedules.state && <div className="wide">{schedules.state}</div>}
      <label>
        Tên ca
        <input
          name="name"
          required
          maxLength={150}
          defaultValue={edit?.shift.name}
          readOnly={!!edit}
        />
      </label>
      <label>
        Mã ca
        <input
          name="code"
          required
          maxLength={50}
          defaultValue={edit?.shift.code}
          readOnly={!!edit}
        />
      </label>
      <label className="wide">
        Buổi
        <select name="slot" defaultValue={edit?.shift.slot} disabled={!!edit}>
          {Object.entries(slots).map(([id, label]) => (
            <option key={id} value={id}>
              {label}
            </option>
          ))}
        </select>
      </label>
      <label>
        Bắt đầu ca
        <DateTimeField name="startTime" kind="time" required defaultValue={previous?.startTime} />
      </label>
      <label>
        Kết thúc ca
        <DateTimeField name="endTime" kind="time" required defaultValue={previous?.endTime} />
      </label>
      <fieldset className="wide ws-shift-window">
        <legend>Cửa sổ nhận giờ vào</legend>
        <label>
          Nhận giờ vào từ
          <DateTimeField name="checkinFrom" kind="time" required defaultValue={previous?.checkinFrom} />
        </label>
        <label>
          Nhận giờ vào đến
          <DateTimeField name="checkinTo" kind="time" required defaultValue={previous?.checkinTo} />
        </label>
      </fieldset>
      <fieldset className="wide ws-shift-window">
        <legend>Cửa sổ nhận giờ ra</legend>
        <label>
          Nhận giờ ra từ
          <DateTimeField name="checkoutFrom" kind="time" required defaultValue={previous?.checkoutFrom} />
        </label>
        <label>
          Nhận giờ ra đến
          <DateTimeField name="checkoutTo" kind="time" required defaultValue={previous?.checkoutTo} />
        </label>
      </fieldset>
      <small className="wide">
        Nhập HH:mm trong cùng ngày, từ 00:00 đến 23:59. Mốc 24:00 nằm ngoài
        phạm vi cửa sổ nhận giờ của ca.
      </small>
      <label>
        Cho phép đi muộn (phút)
        <input
          required
          type="number"
          min="0"
          max="1439"
          name="lateGraceMinutes"
          defaultValue={previous?.lateGraceMinutes}
        />
      </label>
      <label>
        Cho phép về sớm (phút)
        <input
          required
          type="number"
          min="0"
          max="1439"
          name="earlyGraceMinutes"
          defaultValue={previous?.earlyGraceMinutes}
        />
      </label>
      <label>
        Hiệu lực từ
        <DateTimeField name="effectiveFrom" kind="date" required />
      </label>
      <label>
        Đến trước ngày (tùy chọn)
        <DateTimeField name="effectiveTo" kind="date" defaultValue={previous?.effectiveTo ?? ""} />
      </label>
    </Editor>
  );
}
