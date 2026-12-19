import { useId, useState } from "react";
import { Alert, EmptyState, Pagination, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { ActualReview } from "./ActualReview";
import { beneficiary, intervalText, sourceText, type ActualTarget, type QueueRow } from "./actualModel";
import { OvertimeStatus } from "./PersonalRequestContent";
import { confirmationLabels, overtimeDuration } from "./model";

const pageSize = 15;
const columns = ["Đơn và khoảng giờ","Khung đã duyệt","Căn cứ chấm công","Thực tế tính được","Xác nhận"];

export function ConfirmationDesk({ target, select, revision, changed }: {
  target?: ActualTarget; select: (value?: ActualTarget) => void; revision: number; changed: () => void;
}) {
  const workDate = useId();
  const [filters, apply] = useState({ search:"",workDate:"",confirmation:"" });
  const [pages, turn] = useState<number[]>([]);
  const query = new URLSearchParams({ limit:String(pageSize) });
  Object.entries(filters).forEach(([name,value]) => { if (value) query.set(name,value); });
  if (pages.length) query.set("beforeId",String(pages.at(-1)));
  const { data, state } = useData<{ items: QueueRow[]; nextBeforeId: number | null }>(
    target ? null : "/api/overtime/management/confirmation-queue?" + query,revision);
  if (target) return <ActualReview key={target.detailId} target={target} back={() => select()} changed={() => { turn([]); changed(); }} />;

  return (
    <section className="management-ot-detail" aria-label="Hàng đợi xác nhận">
      <form className="panel actual-ot-filters" onSubmit={(event) => {
        event.preventDefault();
        const input = new FormData(event.currentTarget);
        apply({
          search:String(input.get("search") ?? "").trim(),
          workDate:String(input.get("workDate") ?? ""),
          confirmation:String(input.get("confirmation") ?? ""),
        });
        turn([]);
      }}>
        <label>Tìm kiếm<input type="search" name="search" placeholder="Nhân viên hoặc mã đơn" maxLength={150} defaultValue={filters.search} /></label>
        <div><label htmlFor={workDate}>Ngày làm thêm</label>
          <DateTimeField id={workDate} name="workDate" defaultValue={filters.workDate} />
        </div>
        <label>Trạng thái khoảng<select name="confirmation" defaultValue={filters.confirmation}>
          <option value="">Tất cả</option>
          {Object.entries(confirmationLabels).map(([value,text]) => <option key={value} value={value}>{text}</option>)}
        </select></label>
        <button type="submit" className="button button-secondary">Áp dụng</button>
      </form>
      {state}
      {data && (data.items.length ? <div className="panel management-ot-list">
        <TableScroll label="Các khoảng tăng ca đã duyệt">
          <table>
            <thead><tr>{columns.map((column) => <th scope="col" key={column}>{column}</th>)}</tr></thead>
            <tbody>{data.items.map((row) => {
              const line = row.line;
              return <tr key={line.detailId}>
                <td className="personal-ot-code"><strong>{line.requestCode}</strong>
                  <small>{beneficiary(row)}</small><small>{date(line.workDate)} · Khoảng {line.detailNo}</small></td>
                <td>{intervalText(line.approved,line.timezone)}</td>
                <td>{sourceText(line)}</td>
                <td>{overtimeDuration(line.calculation?.seconds)}
                  {line.calculation?.stale && <small>Nguồn đã thay đổi</small>}</td>
                <td><OvertimeStatus value={line.status} label={confirmationLabels[line.status]} /><div>
                  <button type="button" className="text-button" aria-label={`Đối soát ${line.requestCode} khoảng ${line.detailNo}`}
                    onClick={() => select({ employeeId:row.employee.id,requestId:line.requestId,detailId:line.detailId })}>Đối soát</button>
                </div></td>
              </tr>;
            })}</tbody>
          </table>
        </TableScroll>
        <Pagination label="Phân trang hàng đợi xác nhận" onPrevious={pages.length ? () => turn(pages.slice(0,-1)) : undefined}
          onNext={data.nextBeforeId != null ? () => turn([...pages,data.nextBeforeId!]) : undefined}>
          {pages.length*pageSize+1}–{pages.length*pageSize+data.items.length} khoảng
        </Pagination>
      </div> : <>
        <EmptyState title="Không có khoảng tăng ca phù hợp" description="Điều chỉnh bộ lọc để xem các khoảng đã duyệt khác." />
        {!!pages.length && <Pagination label="Phân trang hàng đợi xác nhận" onPrevious={() => turn(pages.slice(0,-1))}>Trang {pages.length+1}</Pagination>}
      </>)}
      <Alert type="info">Có thể xác nhận sau hạn khi đã đối soát căn cứ và ghi lý do.</Alert>
    </section>
  );
}
