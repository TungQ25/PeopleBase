import { useId, useState } from "react";
import { EmptyState, Pagination, TableScroll } from "../../components/Common";
import { Icon } from "../../components/Icon";
import { AttendanceDetail } from "./AttendanceDetail";
import { attendanceResult, date, duration, eventTime, label, nextDate } from "./format";
import { historyPageSize, historyRowKey, historyRows, recordedShiftSeconds, shiftSlots, type HistoryRow } from "./historyRows";
import type { Overview, Period } from "./types";

export type { HistoryRow } from "./historyRows";

const statusGroups = [
  { title: "Lượt chấm công", codes: ["COMPLETE", "INCOMPLETE", "NO_ATTENDANCE"] },
  { title: "Kết quả và yêu cầu", codes: ["ATTENDED", "ABSENT", "EXCUSED_LEAVE", "NOT_REQUIRED"] },
  { title: "Vi phạm", codes: ["LATE", "EARLY_LEAVE"] },
  { title: "Trạng thái tính công", codes: ["NOT_CALCULATED", "STALE"] },
];
const initialFilters = { search: "", slot: "", status: "" };
const columns = ["Ngày", "Ca", "Vào hiệu lực", "Ra hiệu lực", "Thời gian", "Kết quả", "Lượt / vấn đề"];

export function History({ data, period, requestMissing }: {
  data: Overview;
  period?: Period;
  requestMissing?: (row: HistoryRow) => void;
}) {
  const groupId = useId();
  const [filters, setFilters] = useState(initialFilters);
  const [page, setPage] = useState(0);
  const [selection, select] = useState("");
  const [detailOpen, setDetailOpen] = useState(false);
  const rows = historyRows(data, filters);
  const first = page * historyPageSize;
  const shown = rows.slice(first, first + historyPageSize);
  const selected = shown.find(row => historyRowKey(row) === selection);

  function filter(patch: Partial<typeof initialFilters>) {
    setFilters(current => ({ ...current, ...patch }));
    setPage(0);
    select("");
  }

  function turn(next: number) {
    setPage(next);
    select("");
  }

  return (
    <section className="panel ma-panel ma-history" aria-labelledby={groupId + "-heading"}>
      <div className="ma-history-heading">
        <div><h2 id={groupId + "-heading"}>Lịch sử chấm công</h2><p>{date(data.from)} – {date(nextDate(data.to, -1))}</p></div>
        {period && <span className="ma-period-state" aria-label="Trạng thái kỳ công">{label(period.state)}</span>}
      </div>
      <div className="ma-toolbar" aria-label="Lọc lịch sử chấm công">
        <div className="search-box">
          <Icon name="search" />
          <input type="search" aria-label="Tìm theo ngày hoặc ca" placeholder="Tìm theo ngày hoặc ca"
            value={filters.search} onChange={event => filter({ search: event.target.value })} />
        </div>
        <label>Ca làm việc
          <select value={filters.slot} onChange={event => filter({ slot: event.target.value })}>
            <option value="">Tất cả ca</option>
            {shiftSlots.map(slot => <option key={slot} value={slot}>{label(slot)}</option>)}
          </select>
        </label>
        <label>Trạng thái
          <select value={filters.status} onChange={event => filter({ status: event.target.value })}>
            <option value="">Tất cả trạng thái</option>
            {statusGroups.map(group => <optgroup key={group.title} label={group.title}>
              {group.codes.map(code => <option key={code} value={code}>{label(code)}</option>)}
            </optgroup>)}
          </select>
        </label>
      </div>
      {shown.length === 0 ? (
        <EmptyState title="Chưa có ca phù hợp" description="Thay đổi khoảng ngày hoặc bộ lọc để xem dữ liệu." />
      ) : (
        <>
          <TableScroll label="Bảng lịch sử chấm công">
            <table className="ma-history-table">
              <thead><tr>{columns.map(column => <th key={column} scope="col">{column}</th>)}</tr></thead>
              <tbody>{shown.map(row => {
                const { day, shift, result } = row;
                const timezone = day.attendance?.calculation?.timezone ?? day.attendance?.timezone ?? data.timezone;
                const seconds = recordedShiftSeconds(result);
                const key = historyRowKey(row);
                const issues = [result?.lateViolation && "Đi muộn", result?.earlyLeaveViolation && "Về sớm"].filter(Boolean);
                return (
                  <tr key={key} className={selection === key ? "ma-selected-shift" : undefined}>
                    <td><label className="ma-shift-select">
                      <input type="radio" name={groupId} checked={selection === key} onChange={() => select(key)}
                        aria-label={`Chọn ${date(day.workDate)} ${label(shift.slot)}`} />
                      {date(day.workDate)}
                    </label></td>
                    <td>{label(shift.slot)}</td>
                    <td>{eventTime(result?.effectiveCheckIn, timezone)}</td>
                    <td>{eventTime(result?.effectiveCheckOut, timezone)}</td>
                    <td>{seconds === null ? "—" : duration(seconds)}</td>
                    <td>{attendanceResult(result?.presence)}</td>
                    <td>{label(result?.completion ?? day.attendance?.status)}
                      {issues.length > 0 && <small>{issues.join(" · ")}</small>}
                      {!!day.attendance?.openBlockingIssues.length && <small>Có vấn đề trong ngày</small>}
                    </td>
                  </tr>
                );
              })}</tbody>
            </table>
          </TableScroll>
          <Pagination label="Phân trang lịch sử chấm công"
            onPrevious={page > 0 ? () => turn(page - 1) : undefined}
            onNext={first + historyPageSize < rows.length ? () => turn(page + 1) : undefined}>
            {first + 1}–{first + shown.length} / {rows.length}
          </Pagination>
          <button type="button" className="button button-secondary ma-open-shift"
            disabled={!selected} onClick={() => setDetailOpen(true)}>Xem chi tiết ca đã chọn</button>
        </>
      )}
      {detailOpen && selected && (
        <AttendanceDetail row={selected} periods={data.periods} timezone={data.timezone} employeeId={data.employeeId}
          close={() => setDetailOpen(false)}
          requestMissing={requestMissing ? () => { setDetailOpen(false); requestMissing(selected); } : undefined} />
      )}
    </section>
  );
}
