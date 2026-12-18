import { useState } from "react";
import { Alert, EmptyState, Pagination, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { date, label } from "../my-attendance/format";
import { useData } from "../my-attendance/data";
import { IssueReview } from "./IssueReview";
import { issueNames, resolutionText, type Issue } from "./exceptionData";
import type { Page } from "./attendanceDayData";
import type { Employee } from "./dailyAttendanceData";

type Row = { employee: Employee; issue: Issue; slot: string | null };
type Listing = {workDate: string; timezone: string; issues: Page<Row>};

export function Exceptions({initialDate, revision, saved}: {
  initialDate: string; revision: number; saved: (text: string) => void;
}) {
  const [day, selectDay] = useState(initialDate);
  const [invalidDay, invalid] = useState(false);
  const [blocking, selectBlocking] = useState("");
  const [code, selectCode] = useState("");
  const [page, turn] = useState(0);
  const [selected, open] = useState<Row>();
  const query = new URLSearchParams({page:String(page),size:"8"});
  if (day) query.set("workDate",day);
  if (blocking) query.set("blocking",blocking);
  if (code) query.set("code",code);
  const result = useData<Listing>("/api/attendance/exceptions?" + query,revision);
  const data = result.data;
  const [defaultDate, remember] = useState("");
  if (!defaultDate && data) remember(data.workDate);

  return <>
    <section className="panel am-daily" aria-label="Danh sách ngoại lệ chấm công">
      <div className="am-filters">
        <label>Ngày công
          {day || defaultDate ? <DateTimeField defaultValue={day || defaultDate} required onValue={value => {
            invalid(!value); if (value) {selectDay(value);turn(0);}
          }} /> : <input placeholder="DD/MM/YYYY" disabled />}
        </label>
        <label>Trạng thái chặn
          <select value={blocking} onChange={event => {selectBlocking(event.target.value);turn(0);}}>
            <option value="">Tất cả</option>
            <option value="true">Đang chặn</option>
            <option value="false">Không chặn</option>
          </select>
        </label>
        <label>Loại ngoại lệ
          <select value={code} onChange={event => {selectCode(event.target.value);turn(0);}}>
            <option value="">Tất cả</option>
            {Object.entries(issueNames).map(([key,text]) => <option key={key} value={key}>{text}</option>)}
          </select>
        </label>
      </div>
      {invalidDay ? <Alert type="warning">Nhập ngày công hợp lệ để tiếp tục.</Alert> : result.state ?? (data && (
        <>
          {data.issues.items.length ? (
            <TableScroll label="Bảng ngoại lệ chấm công">
              <table className="am-shift-table">
                <thead><tr>{["Ngoại lệ","Nhân viên / Ca","Chặn chốt","Hướng xử lý","Thao tác"].map(text =>
                  <th key={text} scope="col">{text}</th>)}</tr></thead>
                <tbody>{data.issues.items.map(row => (
                  <tr key={row.issue.issueId}>
                    <td>{issueNames[row.issue.code] ?? row.issue.code}<small>#{row.issue.issueId} · {date(row.issue.workDate)}</small></td>
                    <td><strong>{row.employee.name}</strong><small>{row.employee.code}{row.slot ? " · " + label(row.slot) : ""}</small></td>
                    <td>{row.issue.blocking ? "Đang chặn" : "Không chặn"}</td>
                    <td>{resolutionText(row.issue.resolution)}</td>
                    <td><button className="text-button" onClick={() => open(row)}>{row.issue.blocking ? "Xem xét" : "Xem chi tiết"}</button></td>
                  </tr>
                ))}</tbody>
              </table>
            </TableScroll>
          ) : <EmptyState title="Không có ngoại lệ phù hợp" description="Chọn ngày công khác hoặc điều chỉnh bộ lọc." />}
          <Pagination label="Phân trang ngoại lệ"
            onPrevious={page > 0 ? () => turn(page-1) : undefined}
            onNext={(page+1)*data.issues.size < data.issues.total ? () => turn(page+1) : undefined}>
            {data.issues.items.length ? `${page*data.issues.size+1}–${page*data.issues.size+data.issues.items.length} / ${data.issues.total} ngoại lệ` : "0 ngoại lệ"}
          </Pagination>
        </>
      ))}
    </section>
    <Alert type="warning">Kiểm tra ngoại lệ đang chặn trước khi chốt kỳ. Đối chiếu tăng ca cần bằng chứng bao phủ hợp lệ.</Alert>
    {selected && <IssueReview id={selected.issue.issueId} employee={selected.employee.id} name={selected.employee.name}
      day={selected.issue.workDate} close={() => open(undefined)} saved={text => {open(undefined);turn(0);saved(text);}} />}
  </>;
}
