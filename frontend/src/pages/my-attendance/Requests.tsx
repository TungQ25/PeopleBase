import { useState } from "react";
import { Alert, EmptyState, Pagination } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { timestamp } from "../../utils/localDateTime";
import { date, label, nextDate, range } from "./format";
import { message, root, useData } from "./data";
import { RequestDetail } from "./RequestDetail";
import { applicationText, approvalText, requestTypes, type RequestRow, type RequestType } from "./requestModel";

type RequestList = {
  timezone: string;
  availableTypes: RequestType[];
  requests: { total: number; items: RequestRow[] };
};

const pageSize = 10;
const approvals = {
  DRAFT: "Bản nháp",
  PENDING: "Chờ duyệt",
  APPROVED: "Đã duyệt",
  REJECTED: "Từ chối",
  CANCELLED: "Đã rút hoặc hủy",
};

export function Requests({ today, revision, saved }: {
  today: string;
  revision: number;
  saved: (text: string) => void;
}) {
  const [dates, setDates] = useState({ from: nextDate(today, -30), to: nextDate(today) });
  const [type, setType] = useState("ALL");
  const [approvalStatus, setApproval] = useState("");
  const [page, go] = useState(0);
  const [selected, open] = useState<RequestRow>();
  const [error, fail] = useState("");
  const [refreshes, refresh] = useState(0);
  const query = new URLSearchParams({ ...dates, type, page: String(page), size: String(pageSize) });
  if (approvalStatus) query.set("approvalStatus", approvalStatus);
  const { data, state } = useData<RequestList>(root + "requests?" + query, revision + refreshes);
  const rows = data?.requests;

  function reload() {
    open(undefined);
    go(0);
    refresh(n => n + 1);
  }

  return (
    <section className="panel ma-panel ma-history ma-requests" aria-label="Lịch sử yêu cầu">
      <h2>Lịch sử yêu cầu</h2>
      <div className="ma-toolbar ma-request-filters">
        <label>
          Loại đơn
          <select value={type} disabled={!data} onChange={e => {setType(e.target.value); go(0);}}>
            <option value="ALL">Tất cả loại đơn</option>
            {Object.entries(requestTypes).filter(([key]) => data?.availableTypes.includes(key as RequestType) || key === type)
              .map(([key, text]) => <option key={key} value={key}>{text}</option>)}
          </select>
        </label>
        <label>
          Trạng thái duyệt
          <select value={approvalStatus} onChange={e => {setApproval(e.target.value); go(0);}}>
            <option value="">Tất cả trạng thái</option>
            {Object.entries(approvals).map(([key, text]) => <option key={key} value={key}>{text}</option>)}
          </select>
        </label>
        <details className="ma-request-dates">
          <summary>Khoảng ngày tạo</summary>
          <form onSubmit={e => {
            e.preventDefault();
            const form = new FormData(e.currentTarget);
            try {
              setDates(range(String(form.get("from")), String(form.get("last"))));
              go(0);
              fail("");
            } catch (error) {
              fail(message(error));
            }
          }}>
            <div className="ma-toolbar">
              <label>Tạo từ ngày<DateTimeField name="from" defaultValue={dates.from} required /></label>
              <label>Đến hết ngày<DateTimeField name="last" defaultValue={nextDate(dates.to, -1)} required /></label>
              <button className="button button-secondary">Lọc theo ngày tạo</button>
            </div>
            {error && <Alert>{error}</Alert>}
          </form>
        </details>
      </div>
      {state ?? (rows && data && (
        <>
          {rows.items.length ? (
            <div className="table-wrap" tabIndex={0} role="region" aria-label="Bảng lịch sử yêu cầu">
              <table className="ma-request-table">
                <thead>
                  <tr>
                    {["Mã đơn", "Loại đơn / Nội dung", "Thời điểm gửi", "Trạng thái duyệt", "Kết quả áp dụng", "Chi tiết"]
                      .map(text => <th key={text} scope="col">{text}</th>)}
                  </tr>
                </thead>
                <tbody>
                  {rows.items.map(row => (
                    <tr key={row.requestId}>
                      <th scope="row">#{row.requestId}</th>
                      <td>
                        {requestTypes[row.type]}
                        {row.workDate && <small>{date(row.workDate)} · {label(row.slot)} · {label(row.eventType)}</small>}
                      </td>
                      <td>{row.submittedAt ? timestamp(row.submittedAt, data.timezone) : "Chưa gửi"}</td>
                      <td>{approvalText(row)}</td>
                      <td>{applicationText(row)}</td>
                      <td>
                        <button className="text-button" onClick={() => open(row)}>
                          {row.approvalStatus === "REJECTED" ? "Xem lý do" : "Xem chi tiết"}
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : <EmptyState title="Không có đơn phù hợp" description="Thử thay đổi bộ lọc hoặc khoảng ngày tạo." />}
          <p className="ma-application-note">Kỳ đã chốt cần được mở lại trước khi áp dụng đơn bổ sung đã duyệt.</p>
          <Pagination label="Phân trang đơn chấm công"
            onPrevious={page > 0 ? () => go(page - 1) : undefined}
            onNext={(page + 1) * pageSize < rows.total ? () => go(page + 1) : undefined}>
            {rows.items.length ? `${page * pageSize + 1}–${page * pageSize + rows.items.length} / ${rows.total} đơn` : "0 đơn"}
          </Pagination>
        </>
      ))}
      {selected && data && (
        <RequestDetail row={selected} timezone={data.timezone} close={() => open(undefined)} reload={reload}
          saved={text => {open(undefined); go(0); saved(text);}} />
      )}
    </section>
  );
}
