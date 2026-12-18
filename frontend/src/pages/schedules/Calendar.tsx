import { useRef, useState } from "react";
import { Alert } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { timestamp } from "../../utils/localDateTime";
import { adjacentMonth, calendarMonth, holidayTypes } from "./calendarMonth";
import { Add, Table } from "./common";
import { date, root, useList } from "./data";
import {
  HolidayEditor,
  type Holiday,
  type HolidayEdit,
  type HolidayReceipt,
} from "./HolidayEditor";

const weekdays = [
  ["T2", "Thứ Hai"], ["T3", "Thứ Ba"], ["T4", "Thứ Tư"], ["T5", "Thứ Năm"],
  ["T6", "Thứ Sáu"], ["T7", "Thứ Bảy"], ["CN", "Chủ nhật"],
];

const businessMonth = () => new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Ho_Chi_Minh" })
  .format(new Date()).slice(0, 7);

export function Calendar() {
  const { can } = useAuth();
  const canCorrect = can("attendance.correct_schedule_source", ["ORGANIZATION"]);
  const [month, setMonth] = useState(businessMonth);
  const [monthKey, refreshField] = useState(0);
  const [showInactive, toggleInactive] = useState(false);
  const [selected, select] = useState<number>();
  const [edit, setEdit] = useState<HolidayEdit>();
  const [revision, reload] = useState(0);
  const [notice, setNotice] = useState<HolidayReceipt>();
  const historyHeading = useRef<HTMLHeadingElement>(null);
  const range = month ? calendarMonth(month) : null;
  const path = root + "calendar-days";
  const listed = useList<Holiday[]>(range
    ? path + "?" + new URLSearchParams({ from: range.from, to: range.to, includeInactive: "true" })
    : null, revision);
  const history = useList<Holiday[]>(selected ? path + "/" + selected + "/revisions" : null, revision);
  const current = history.data?.[0];
  const byDate = new Map(listed.data?.map((item) => [item.date, item]));
  const visible = listed.data?.filter((item) => item.active || showInactive);

  function navigate(value: string) {
    setMonth(value);
    select(undefined);
    setNotice(undefined);
  }

  function openHistory(id: number) {
    select(id);
    historyHeading.current?.focus();
  }

  return (
    <div className="ws-calendar">
      <div className="ws-bar">
        <h2>Lịch ngày nghỉ và ngày lễ</h2>
        <Add click={() => setEdit({})}>Thêm ngày nghỉ</Add>
      </div>
      <div className="ws-calendar-month">
        <label>
          Tháng
          <DateTimeField key={monthKey} kind="month" defaultValue={month} onValue={navigate} />
        </label>
        <button type="button" className="button button-secondary" onClick={() => {
          navigate(adjacentMonth(month || businessMonth(), -1));
          refreshField((n) => n + 1);
        }}>
          Tháng trước
        </button>
        <button type="button" className="button button-secondary" onClick={() => {
          navigate(adjacentMonth(month || businessMonth(), 1));
          refreshField((n) => n + 1);
        }}>
          Tháng sau
        </button>
      </div>
      {notice && (
        <Alert type={notice.warning ? "warning" : "success"} onClose={() => setNotice(undefined)}>
          {notice.text}
        </Alert>
      )}
      {listed.state}
      {range && listed.data && (
        <section className="panel ws-panel ws-calendar-panel" aria-label="Lịch theo tháng">
          <table className="ws-calendar-grid" aria-label={"Lịch tháng " + month.slice(5) + "/" + month.slice(0, 4)}>
            <thead>
              <tr>{weekdays.map(([short, label]) => (
                <th key={short} scope="col" aria-label={label}>{short}</th>
              ))}</tr>
            </thead>
            <tbody>
              {range.weeks.map((week, index) => (
                <tr key={index}>
                  {week.map((day, column) => {
                    const item = day ? byDate.get(day) : undefined;
                    return <td key={column}>
                      {day && (
                        <button
                          type="button"
                          className={item?.active ? "special" : undefined}
                          aria-label={item
                            ? date(day) + " · " + item.name + (item.active ? "" : " · Ngừng áp dụng")
                            : date(day) + " · Thêm ngày nghỉ"}
                          onClick={() => item ? openHistory(item.id) : setEdit({ day })}
                        >
                          {Number(day.slice(8))}
                          {item?.active && <small>{item.name}</small>}
                        </button>
                      )}
                    </td>;
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      )}
      {visible && (
        <>
          <div className="ws-bar">
            <h2>Ngày nghỉ trong tháng</h2>
            <label className="ws-calendar-toggle">
              <input type="checkbox" checked={showInactive} onChange={(event) => toggleInactive(event.target.checked)} />
              Hiện ngày đã ngừng áp dụng
            </label>
          </div>
          <Table
            label="Danh sách ngày nghỉ"
            empty={showInactive ? "Tháng này chưa có cấu hình ngày nghỉ" : "Tháng này chưa có ngày nghỉ đang áp dụng"}
            heads={["Ngày", "Tên ngày nghỉ", "Thời lượng", "Thao tác"]}
            rows={visible.map((item) => (
              <tr key={item.id}>
                <td>{date(item.date)}</td>
                <td>
                  <strong>{item.name}</strong>
                  <small>{holidayTypes[item.dayType]} · v{item.revisionNo}{!item.active && " · Ngừng áp dụng"}</small>
                </td>
                <td>Cả ngày</td>
                <td>
                  <button className="text-button" aria-label={"Xem " + item.name}
                    onClick={() => openHistory(item.id)}>Xem</button>
                  <button className="text-button" aria-label={"Điều chỉnh " + item.name}
                    onClick={() => setEdit({ item })}>Điều chỉnh</button>
                </td>
              </tr>
            ))}
          />
        </>
      )}
      <p className="ws-note">
        <strong>Bảo toàn nguồn chấm công. </strong>
        Ngày nghỉ áp dụng cả ngày. Ca đã lưu vẫn được giữ để đối chiếu, Chủ nhật vẫn là ngày nghỉ thường.
      </p>
      <section className="panel ws-panel" aria-labelledby="ws-calendar-history">
        <div className="ws-bar">
          <h2 id="ws-calendar-history" tabIndex={-1} ref={historyHeading}>Lịch sử phiên bản ngày nghỉ</h2>
          {selected && <button className="text-button" onClick={() => select(undefined)}>Đóng chi tiết</button>}
        </div>
        {!selected && <p>Chọn ngày nghỉ trên lịch hoặc trong danh sách để xem lịch sử.</p>}
        {history.state}
        {current && history.data && (
          <>
            <div className="ws-bar">
              <strong>{date(current.date)} · {current.name} · #{current.id}</strong>
              <div>
                <button className="text-button" onClick={() => setEdit({ item: current })}>Điều chỉnh</button>
                {canCorrect && <button className="text-button" onClick={() => setEdit({ item: current, correction: true })}>
                  Hiệu chỉnh nguồn
                </button>}
              </div>
            </div>
            <Table label="Bảng lịch sử phiên bản ngày nghỉ"
              heads={["Phiên bản", "Tên và loại ngày", "Trạng thái", "Thời điểm lưu", "Tài khoản"]}
              rows={history.data.map((item) => (
                <tr key={item.revisionNo}>
                  <td>v{item.revisionNo}</td>
                  <td>{item.name}<small>{holidayTypes[item.dayType]}</small></td>
                  <td>{item.active ? "Đang áp dụng" : "Ngừng áp dụng"}</td>
                  <td>{item.createdAt ? timestamp(item.createdAt) : "—"}</td>
                  <td>{item.createdById === null ? "—" : "#" + item.createdById}</td>
                </tr>
              ))}
            />
          </>
        )}
        <details>
          <summary>Tra cứu theo ID ngày nghỉ</summary>
          <form className="ws-tools" onSubmit={(event) => {
            event.preventDefault();
            const id = Number(new FormData(event.currentTarget).get("id"));
            if (Number.isSafeInteger(id) && id > 0) openHistory(id);
          }}>
            <label>ID ngày nghỉ<input name="id" required type="number" min="1" max={Number.MAX_SAFE_INTEGER} /></label>
            <button className="button button-secondary">Tra cứu</button>
          </form>
        </details>
      </section>
      {edit && <HolidayEditor edit={edit} canCorrect={canCorrect} close={() => setEdit(undefined)}
        saved={(receipt) => {
          setEdit(undefined);
          setMonth(receipt.day.slice(0, 7));
          refreshField((n) => n + 1);
          select(receipt.id);
          setNotice(receipt);
          reload((n) => n + 1);
        }} />}
    </div>
  );
}
