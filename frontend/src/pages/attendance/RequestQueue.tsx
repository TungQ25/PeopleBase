import { useState, type ReactNode } from "react";
import { EmptyState, Pagination, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useData } from "../my-attendance/data";
import type { Page } from "./attendanceDayData";
import { requestStatus, type RequestRow } from "./requestData";

type QueueData = {timezone:string; departments:{id:number;name:string}[]; requests:Page<RequestRow>};

export function RequestQueue({path,title,headers,statuses,revision,render}:{
  path:string;title:string;headers:string[];statuses:string[];revision:number;
  render:(row:RequestRow,timezone:string)=>ReactNode;
}) {
  const [search,setSearch] = useState("");
  const [status,setStatus] = useState("");
  const [department,setDepartment] = useState("");
  const [submitted,setSubmitted] = useState("");
  const [page,turn] = useState(0);
  const query = new URLSearchParams({size:"8",page:String(page)});
  if (search) query.set("search",search);
  if (status) query.set("status",status);
  if (department) query.set("departmentId",department);
  if (submitted) query.set("submittedDate",submitted);
  const result = useData<QueueData>(path + "?" + query,revision);
  const data = result.data;
  const [departments,remember] = useState<QueueData["departments"]>([]);
  if (data && data.departments !== departments) remember(data.departments);

  return <section className="panel am-daily" aria-label={title}>
    <form className="am-request-filters" onSubmit={event => {
      event.preventDefault();
      const form = new FormData(event.currentTarget);
      setSearch(String(form.get("search") ?? "").trim());
      setSubmitted(String(form.get("submitted") ?? ""));
      turn(0);
    }}>
      <div className="am-search">
        <label>Tìm kiếm<input type="search" name="search" maxLength={150} placeholder="Tên, mã nhân viên hoặc mã đơn" /></label>
        <button className="button button-secondary">Tra cứu</button>
      </div>
      <div className="am-filters">
        <label>Trạng thái
          <select value={status} onChange={e => {setStatus(e.target.value);turn(0);}}>
            <option value="">Tất cả</option>
            {statuses.map(value => <option value={value} key={value}>{requestStatus(value)}</option>)}
          </select>
        </label>
        <label>Phòng ban
          <select value={department} onChange={e => {setDepartment(e.target.value);turn(0);}}>
            <option value="">Tất cả</option>
            {departments.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
          </select>
        </label>
        <label>Ngày gửi<DateTimeField name="submitted" /></label>
      </div>
    </form>
    {result.state}
    {data && (data.requests.items.length ? <TableScroll label={title}>
      <table className="am-shift-table">
        <thead><tr>{headers.map(text => <th key={text} scope="col">{text}</th>)}</tr></thead>
        <tbody>{data.requests.items.map(row => <tr key={row.id}>{render(row,data.timezone)}</tr>)}</tbody>
      </table>
    </TableScroll> : <EmptyState title="Không có đơn phù hợp" description="Điều chỉnh bộ lọc để tra cứu đơn trong phạm vi được xem." />)}
    {data && <Pagination label="Phân trang đơn"
      onPrevious={page > 0 ? () => turn(page-1) : undefined}
      onNext={(page+1)*data.requests.size < data.requests.total ? () => turn(page+1) : undefined}>
      {data.requests.total} đơn · Trang {page+1}
    </Pagination>}
  </section>;
}
