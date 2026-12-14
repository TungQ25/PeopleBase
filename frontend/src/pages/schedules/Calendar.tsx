import { useState } from "react";
import { root, post, useList, Table, Add, date, Editor } from "./common";
import { Alert } from "../../components/Common";
const kinds = { PUBLIC_HOLIDAY: "Ngày lễ", COMPANY_DAY_OFF: "Công ty nghỉ" };
type Holiday = {
  id: number;
  date: string;
  name: string;
  dayType: keyof typeof kinds;
  revisionNo: number;
  active: boolean;
};
export function Calendar() {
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
          <input
            type="month"
            required
            value={month}
            onChange={(e) => {
              change(e.target.value);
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
            {["T2", "T3", "T4", "T5", "T6", "T7", "CN"].map((d) => (
              <strong key={d}>{d}</strong>
            ))}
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
            heads={["Ngày", "Tên", "Loại", "Phiên bản", "Thao tác"]}
            empty="Tháng này chưa có ngày nghỉ đặc biệt"
            rows={days.data.map((h) => (
              <tr key={h.id}>
                <td>{date(h.date)}</td>
                <td>{h.name}</td>
                <td>{kinds[h.dayType]}</td>
                <td>v{h.revisionNo}</td>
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
      {edit && (
        <Editor
          title={edit.item ? "Điều chỉnh ngày nghỉ" : "Thêm ngày nghỉ"}
          close={() => set(undefined)}
          save={async (v) => {
            const h = edit.item;
            const body = { name: v.name, dayType: v.dayType, reason: v.reason };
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
                date(result.date),
            );
            set(undefined);
          }}
        >
          <label>
            Ngày
            <input
              type="date"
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
            Tên ngày nghỉ
            <input
              required
              name="name"
              maxLength={150}
              defaultValue={edit.item?.name}
            />
          </label>
          {edit.item && (
            <label>
              Trạng thái
              <select name="active">
                <option value="true">Áp dụng</option>
                <option value="false">Ngừng áp dụng</option>
              </select>
            </label>
          )}
          <small className="wide">
            Áp dụng cho toàn công ty. Ngày đã sử dụng hoặc đã khóa cần đối soát
            riêng. Ngày ngừng áp dụng sẽ ẩn khỏi lịch.
          </small>
        </Editor>
      )}
    </div>
  );
}
