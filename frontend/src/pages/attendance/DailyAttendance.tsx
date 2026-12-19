import { useState } from "react";
import { Alert, EmptyState, Pagination } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { Icon } from "../../components/Icon";
import type { Employee, useDailyAttendance } from "./dailyAttendanceData";
import { attendanceResult, eventTime, label } from "../my-attendance/format";

const filterOptions = {
  slot: [["MORNING_SHIFT", "Ca sáng"], ["AFTERNOON_SHIFT", "Ca chiều"]],
  completion: [["COMPLETE", "Đủ lượt"], ["INCOMPLETE", "Thiếu lượt"], ["NO_ATTENDANCE", "Chưa có lượt"], ["UNAVAILABLE", "Chưa có kết quả tính"]],
  presence: [["ATTENDED", "Có mặt"], ["ABSENT", "Vắng"], ["EXCUSED_LEAVE", "Nghỉ được duyệt"], ["NOT_REQUIRED", "Không yêu cầu"], ["UNAVAILABLE", "Chưa xác định"]],
  issue: [["BLOCKING", "Đang chặn"], ["OPEN", "Đang mở, không chặn"], ["RESOLVED", "Đã xử lý"], ["NONE", "Không có ngoại lệ"]],
};
const issues: Record<string, string> = {
  BLOCKING: "Đang chặn",
  OPEN: "Đang mở",
  RESOLVED: "Đã xử lý",
};

export function DailyAttendance({data, state, filters, options, change, page, turn, open}: ReturnType<typeof useDailyAttendance> & {
  open: (employee: Employee, day: string, slot: string) => void;
}) {
  const result = data?.shifts;
  const [search, setSearch] = useState(filters.search);
  const [dateError, setDateError] = useState(false);
  const renderSelect = (key: keyof typeof filterOptions, title: string) => (
    <label>{title}
      <select value={filters[key]} onChange={e => change(key,e.target.value)}>
        <option value="">Tất cả</option>
        {filterOptions[key].map(([value,text]) => <option key={value} value={value}>{text}</option>)}
      </select>
    </label>
  );
  return (
    <section className="panel am-daily" aria-label="Chấm công theo ngày">
      <h2>Chấm công theo ngày</h2>
      <form className="am-search" onSubmit={e => {e.preventDefault(); change("search",search.trim());}}>
        <label>Tìm kiếm
          <div className="search-box"><Icon name="search" />
            <input type="search" value={search} maxLength={160} placeholder="Tên hoặc mã nhân viên"
              onChange={e => {setSearch(e.target.value); if (!e.target.value) change("search","");}} />
          </div>
        </label>
        <button className="button button-secondary">Tìm</button>
      </form>
      <div className="am-filters">
        <label>Ngày công
          {options ? (
            <DateTimeField defaultValue={filters.workDate || options.workDate} required onValue={value => {
              setDateError(!value);
              if (value) change("workDate",value);
            }} />
          ) : <input placeholder="DD/MM/YYYY" disabled />}
        </label>
        <label>Phòng ban
          <select value={filters.departmentId} disabled={!options || dateError || (!!filters.workDate && options.workDate !== filters.workDate)}
            onChange={e => change("departmentId",e.target.value)}>
            <option value="">Tất cả phòng ban</option>
            {options?.departments.map(d => <option key={d.id} value={d.id}>{d.name}</option>)}
          </select>
        </label>
        {renderSelect("slot","Ca làm việc")}
        {renderSelect("completion","Mức đủ lượt")}
        {renderSelect("presence","Kết quả")}
        {renderSelect("issue","Trạng thái ngoại lệ")}
      </div>
      {dateError ? <Alert type="warning">Nhập ngày công hợp lệ để tiếp tục.</Alert> : state ?? (result && data && (
        <>
          {result.items.length ? (
            <div className="table-wrap" role="region" tabIndex={0} aria-label="Danh sách ca chấm công">
              <table className="am-shift-table">
                <thead><tr>
                  {["Nhân viên","Ca","Vào / Ra","Mức đủ lượt","Kết quả","Ngoại lệ","Thao tác"].map(text => <th key={text} scope="col">{text}</th>)}
                </tr></thead>
                <tbody>{result.items.map(row => (
                  <tr key={row.employee.id + row.slot}>
                    <td><strong>{row.employee.name}</strong><small>{row.employee.code}{row.employee.departmentName && " · " + row.employee.departmentName}</small></td>
                    <td>{label(row.slot)}</td>
                    <td className="am-shift-time">{eventTime(row.effectiveCheckIn,row.timezone)} / {eventTime(row.effectiveCheckOut,row.timezone)}</td>
                    <td>{row.completion === "UNAVAILABLE" ? "Chưa có kết quả tính" : label(row.completion)}</td>
                    <td>{row.presence === "UNAVAILABLE" ? "Chưa xác định" : attendanceResult(row.presence)}
                      {row.resultSource === "FINALIZED" && <small>Đã chốt</small>}</td>
                    <td>{issues[row.issueStatus] ?? "—"}
                      {row.late && <small>Đi muộn</small>}{row.earlyLeave && <small>Về sớm</small>}</td>
                    <td><button id={`am-open-${row.employee.id}-${row.slot}`} className="text-button" onClick={() => open(row.employee,data.workDate,row.slot)}>
                      Xem
                    </button></td>
                  </tr>
                ))}</tbody>
              </table>
            </div>
          ) : <EmptyState title="Không có ca phù hợp" description="Chọn ngày công khác hoặc điều chỉnh bộ lọc." />}
          <Pagination label="Phân trang danh sách ca"
            onPrevious={page > 0 ? () => turn(page - 1) : undefined}
            onNext={(page + 1) * result.size < result.total ? () => turn(page + 1) : undefined}>
            {result.items.length ? `${page * result.size + 1}–${page * result.size + result.items.length} / ${result.total} ca` : "0 ca"}
          </Pagination>
        </>
      ))}
    </section>
  );
}
