import { CreationHistory, type Creation } from "./common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { useState } from "react";
import { root, post, useList, date } from "./data";
import { Table, Add, Editor } from "./common";

import { Alert } from "../../components/Common";
const kinds = { PUBLIC_HOLIDAY: "Ngày lễ", COMPANY_DAY_OFF: "Công ty nghỉ" };
type Holiday = Creation & {
  id: number;
  date: string;
  name: string;
  dayType: keyof typeof kinds;
  revisionNo: number;
  active: boolean;
};
export function Calendar() {
  const { can } = useAuth();
  const [lookup, find] = useState("");
  const [month, change] = useState(() =>
    new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Ho_Chi_Minh" })
      .format(new Date())
      .slice(0, 7),
  );
  const [edit, set] = useState<{ item?: Holiday; day?: string }>();
  const [revision, reload] = useState(0),
    [notice, message] = useState("");
  const start = month + "-01",
    first = new Date(start + "T00:00:00Z");
  const length = new Date(
    Date.UTC(first.getUTCFullYear(), first.getUTCMonth() + 1, 0),
  ).getUTCDate();
  const path = "calendar-days";
  const found = useList<Holiday>(
    lookup ? root + path + "/" + lookup : null,
    revision,
  );
  const days = useList<Holiday[]>(
    month
      ? root + path + "?from=" + start + "&to=" + month + "-" + length
      : null,
    revision,
  );
  return (
    <div className="panel ws-panel">
      <div className="ws-bar">
        <h2>Lịch nghỉ cả ngày</h2>
        <Add click={() => set({})}>Thêm ngày nghỉ</Add>
      </div>
      <div className="ws-tools">
        <label>
          Tháng
          <DateTimeField
            kind="month"
            required
            key={revision}
            defaultValue={month}
            onValue={(value) => {
              change(value);
              message("");
            }}
          />
        </label>
      </div>
      {notice && (
        <Alert type="success" onClose={() => message("")}>
          {notice}
        </Alert>
      )}
      {days.state}
      {days.data && (
        <>
          <div className="ws-grid">
            {["Thứ 2", "Thứ 3", "Thứ 4", "Thứ 5", "Thứ 6", "Thứ 7", "CN"].map(
              (d) => (
                <strong key={d}>{d}</strong>
              ),
            )}
            {Array.from({ length }, (_, i) => {
              const day = month + "-" + String(i + 1).padStart(2, "0");
              const item = days.data?.find((x) => x.date === day);
              return (
                <button
                  key={day}
                  style={
                    i === 0
                      ? { gridColumnStart: ((first.getUTCDay() + 6) % 7) + 1 }
                      : undefined
                  }
                  aria-label={
                    date(day) + " " + (item?.name ?? "Thêm ngày nghỉ")
                  }
                  className={item ? "special" : ""}
                  onClick={() => set({ item, day })}
                >
                  {i + 1}
                  {item && <small>{item.name}</small>}
                </button>
              );
            })}
          </div>
          <Table
            heads={["Ngày", "Tên ngày nghỉ", "Thời lượng", "Thao tác"]}
            empty="Tháng này chưa có ngày nghỉ đặc biệt"
            rows={days.data.map((h) => (
              <tr key={h.id}>
                <td>{date(h.date)}</td>
                <td>
                  {h.name}
                  <small>
                    {kinds[h.dayType]} · ID {h.id} · v{h.revisionNo}
                  </small>
                </td>
                <td>Cả ngày</td>
                <td>
                  <button
                    className="text-button"
                    onClick={() => set({ item: h, day: h.date })}
                  >
                    Điều chỉnh
                  </button>
                </td>
              </tr>
            ))}
          />
        </>
      )}
      <p className="ws-note">
        <strong>Quy tắc ngày nghỉ</strong>Ngày nghỉ áp dụng cho cả ngày. Lịch
        gốc được giữ lại để đối chiếu, nhân viên không cần chấm công theo ca
        thông thường.
      </p>
      {days.data && (
        <CreationHistory
          entries={(days.data ?? []).map((h) => ({
            ...h,
            title: h.name + " · " + date(h.date),
          }))}
        />
      )}
      <details>
        <summary>Tra cứu theo ID, kể cả ngày đã ngừng áp dụng</summary>
        <form
          className="ws-tools"
          onSubmit={(e) => {
            e.preventDefault();
            find(String(new FormData(e.currentTarget).get("id")));
          }}
        >
          <label>
            ID ngày nghỉ
            <input name="id" required type="number" min="1" />
          </label>
          <button className="button button-secondary">Tra cứu</button>
        </form>
        {found.state}
        {found.data && (
          <div className="ws-bar">
            {date(found.data.date)} · {found.data.name} ·{" "}
            {found.data.active ? "Đang áp dụng" : "Ngừng áp dụng"}
            <button
              className="text-button"
              onClick={() => set({ item: found.data, day: found.data?.date })}
            >
              Điều chỉnh ngày này
            </button>
          </div>
        )}
      </details>
      {edit && (
        <Editor
          hint={
            <>
              <strong>Ảnh hưởng tới lịch</strong>Áp dụng cho toàn công ty. Giữ
              lại lịch gốc để đối chiếu. Ngày đã sử dụng hoặc đã khóa cần đối
              soát riêng.
            </>
          }
          submit="Lưu ngày nghỉ"
          title={edit.item ? "Điều chỉnh ngày nghỉ" : "Thêm ngày nghỉ"}
          close={() => set(undefined)}
          save={async (v) => {
            const h = edit.item;
            const body = { name: v.name, dayType: v.dayType, reason: v.reason };
            if (v.mode === "correct") {
              const corrected = await post<{
                calendarId: number;
                corrections: unknown[];
              }>(path + "/corrections", {
                ...body,
                workDate: v.date,
                expectedRevisionNo: h?.revisionNo ?? -1,
                active: h ? v.active === "true" : true,
              });
              change(v.date.slice(0, 7));
              reload((n) => n + 1);
              message(
                "Đã hiệu chỉnh ngày #" +
                  corrected.calendarId +
                  " · " +
                  corrected.corrections.length +
                  " thay đổi nguồn lịch. Kiểm tra lịch sử từng nhân viên.",
              );
              set(undefined);
              return;
            }
            const result = await post<Holiday>(
              h ? path + "/" + h.id + "/adjustments" : path,
              h
                ? {
                    ...body,
                    expectedRevisionNo: h.revisionNo,
                    active: v.active === "true",
                  }
                : { ...body, date: v.date },
            );
            change(result.date.slice(0, 7));
            reload((n) => n + 1);
            message(
              (result.active ? "Đã lưu " : "Đã ngừng áp dụng ") +
                result.name +
                " · " +
                date(result.date) +
                " · ID " +
                result.id,
            );
            set(undefined);
          }}
        >
          <label className="wide">
            Tên ngày nghỉ
            <input
              required
              name="name"
              maxLength={150}
              defaultValue={edit.item?.name}
            />
          </label>
          <label className="wide">
            Ngày
            <DateTimeField
              kind="date"
              required
              name="date"
              readOnly={!!edit.item}
              defaultValue={edit.day}
            />
          </label>
          <label>
            Loại ngày
            <select name="dayType" defaultValue={edit.item?.dayType}>
              {Object.entries(kinds).map(([id, label]) => (
                <option key={id} value={id}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          <label>
            Thời lượng
            <input readOnly value="Cả ngày" />
          </label>{" "}
          {edit.item && (
            <label>
              Trạng thái
              <select name="active" defaultValue={String(edit.item.active)}>
                <option value="true">Áp dụng</option>
                <option value="false">Ngừng áp dụng</option>
              </select>
            </label>
          )}
          {can("attendance.correct_schedule_source", ["ORGANIZATION"]) && (
            <label className="wide">
              Cách ghi
              <select name="mode">
                <option value="normal">Cập nhật thông thường</option>
                <option value="correct">
                  Hiệu chỉnh nguồn đã sử dụng cho toàn công ty
                </option>
              </select>
            </label>
          )}
        </Editor>
      )}
    </div>
  );
}
