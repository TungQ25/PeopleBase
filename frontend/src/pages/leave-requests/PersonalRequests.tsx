import { useState } from "react";
import { Alert, EmptyState, Pagination, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { timestamp } from "../../utils/localDateTime";
import { days } from "../leave-balances/annualData";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { Detail } from "./Requests";
import { statuses, types, units, type Context } from "./data";

const pageSize = 15;
const filters = ["DRAFT", "PENDING", "PENDING_MANAGER_APPROVAL", "PENDING_HR_APPROVAL",
  "APPROVED", "REJECTED", "CANCELLED", "PENDING_CANCELLATION_APPROVAL"];

type Row = {
  id: number;
  requestCode: string;
  leaveType: string;
  status: string;
  firstDate: string;
  lastDate: string;
  requestedDays: number;
  reason: string;
  createdAt: string;
  units: string[];
  cancellationStatus: string | null;
};

export function PersonalRequests(ctx: Context) {
  const [query, set] = useState("");
  const [pages, turn] = useState<number[]>([]);
  const [error, fail] = useState("");
  const [formKey, resetDates] = useState(0);
  const [selected, select] = useState<number>();
  const params = new URLSearchParams(query);
  const cursor = pages.at(-1);
  params.set("limit", String(pageSize));
  if (cursor) params.set("beforeId", String(cursor));
  const { data, state } = useData<{ items: Row[]; nextBeforeId: number | null; timezone: string }>(
    "/api/me/leave/requests?" + params, ctx.revision,
  );
  const first = pages.length * pageSize + 1;
  const last = first + (data?.items.length ?? 0) - 1;
  const next = data?.nextBeforeId;

  return (
    <section className="panel ws-panel personal-leave-requests" aria-label="Danh sách đơn của tôi">
      <h2>Đơn của tôi</h2>
      <form onReset={() => {
        set("");
        turn([]);
        fail("");
        resetDates((value) => value + 1);
      }} onSubmit={(event) => {
        event.preventDefault();
        const values = new URLSearchParams();
        for (const [key, value] of new FormData(event.currentTarget)) {
          if (String(value).trim()) values.set(key, String(value).trim());
        }
        const from = values.get("from"), to = values.get("to");
        if (from && to && from > to) {
          fail("Ngày kết thúc phải từ ngày bắt đầu trở đi.");
          return;
        }
        fail("");
        turn([]);
        set(values.toString());
      }}>
        <div className="personal-leave-filters">
          <label>Tìm kiếm<input type="search" name="search" placeholder="Mã đơn hoặc loại nghỉ" maxLength={150} /></label>
          <label>Loại nghỉ<select name="leaveType" aria-label="Loại nghỉ">
            <option value="">Tất cả loại nghỉ</option>
            {Object.entries(types).map(([key,name]) => <option key={key} value={key}>{name}</option>)}
          </select></label>
          <label>Trạng thái<select name="status" aria-label="Trạng thái">
            <option value="">Tất cả trạng thái</option>
            {filters.map((status) => <option key={status} value={status}>{statuses[status]}</option>)}
          </select></label>
          <fieldset key={formKey} className="personal-leave-dates">
            <legend>Khoảng ngày nghỉ</legend>
            <label>Từ ngày<DateTimeField name="from" /></label>
            <label>Đến ngày<DateTimeField name="to" /></label>
          </fieldset>
        </div>
        <div className="ws-tools personal-leave-filter-actions">
          <button type="submit" className="button button-secondary">Áp dụng bộ lọc</button>
          <button type="reset" className="text-button">Xóa bộ lọc</button>
        </div>
      </form>
      {error && <Alert>{error}</Alert>}
      {state}
      {data && (data.items.length ? (
        <TableScroll label="Đơn nghỉ cá nhân">
          <table>
            <thead><tr>
              {["Mã đơn", "Loại nghỉ", "Ngày / ca", "Số ngày", "Lý do", "Trạng thái", "Ngày tạo", "Thao tác"].map((name) => (
                <th key={name} scope="col">{name}</th>
              ))}
            </tr></thead>
            <tbody>{data.items.map((row) => (
              <tr key={row.id}>
                <td className="personal-leave-code"><strong>{row.requestCode}</strong></td>
                <td>{types[row.leaveType] ?? row.leaveType}</td>
                <td>
                  {date(row.firstDate)}{row.firstDate !== row.lastDate && <> – {date(row.lastDate)}</>}
                  <small>{row.units.map((unit) => units[unit] ?? unit).join(", ")}</small>
                </td>
                <td>{days(row.requestedDays)}</td>
                <td className="personal-leave-reason">{row.reason}</td>
                <td>{statuses[row.status] ?? row.status}
                  {row.cancellationStatus && <small>Yêu cầu hủy · {
                    row.cancellationStatus === "PENDING_CANCELLATION_APPROVAL" ? "Đang chờ duyệt"
                      : statuses[row.cancellationStatus] ?? row.cancellationStatus
                  }</small>}
                </td>
                <td>{timestamp(row.createdAt,data.timezone).split(",")[0]}</td>
                <td><button type="button" className="text-button" aria-label={"Xem đơn " + row.requestCode}
                  onClick={() => select(row.id)}>Chi tiết</button></td>
              </tr>
            ))}</tbody>
          </table>
        </TableScroll>
      ) : <EmptyState title="Không có đơn nghỉ phù hợp" description="Thử tìm theo mã đơn, chọn loại nghỉ khác hoặc xóa bộ lọc." />)}
      {!!data?.items.length && (
        <Pagination label="Phân trang đơn nghỉ cá nhân"
          onPrevious={pages.length > 0 ? () => turn(pages.slice(0,-1)) : undefined}
          onNext={next != null ? () => turn([...pages, next]) : undefined}>
          {first}–{last}{next == null ? " / " + last : ""} đơn
        </Pagination>
      )}
      {selected && <Detail {...ctx} id={selected} close={() => select(undefined)} />}
    </section>
  );
}
