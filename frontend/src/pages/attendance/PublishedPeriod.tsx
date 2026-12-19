import { useState } from "react";
import { Alert,EmptyState,Pagination,TableScroll } from "../../components/Common";
import { date,label } from "../my-attendance/format";
import { useData } from "../my-attendance/data";
import { timestamp } from "../../utils/localDateTime";
import { periodRoot } from "./periodData";
import { publicationTime,type PublishedResults } from "./publishedPeriodData";
import type { Period } from "./periodRules";

export function PublishedPeriod({period,sequence,timezone,revision}:{
  period:Period;sequence:number;timezone:string;revision:number;
}) {
  const [page,turn] = useState(0);
  const result = useData<PublishedResults>(periodRoot+"/"+period.id+"/versions/"+sequence+"/results?page="+page+"&size=12",revision);
  const data = result.data;
  return <>
    <Alert type="info">Đang xem bản chốt chỉ đọc phiên {sequence}.
      {period.currentFinalizedVersionNo===sequence ? " Đây là phiên công bố gần nhất." : " Đây là phiên lịch sử."}
      {period.state !== "FINALIZED" && " Kỳ đang sử dụng luồng rà soát dữ liệu làm việc."}</Alert>
    {result.state}
    {data && <>
      {data.version.finalizedAt && <p>Công bố {timestamp(data.version.finalizedAt,timezone)}
        {data.version.finalizedById ? " · Tài khoản #"+data.version.finalizedById : ""} · Bản ghi phiên #{data.version.periodVersionId}</p>}
      <TableScroll label="Tổng hợp phiên đã chốt">
        <table className="ws-metric-table">
          <thead><tr><th scope="col">Chỉ số</th><th scope="col">Giá trị</th><th scope="col">Nguồn</th></tr></thead>
          <tbody>
            <tr><td>Ca có kết quả trong bản chốt</td><td>{data.summary.resultCount}</td><td>Phiên {sequence}</td></tr>
            <tr><td>Nhân viên trong bản chốt</td><td>{data.summary.employeeCount}</td><td>Phiên {sequence}</td></tr>
            <tr><td>Ngày công công bố</td><td>{data.summary.employeeDayCount ?? "—"}</td><td>
              {data.summary.employeeDayCount==null ? "Phiên cũ chỉ ghi theo ca" : "Tham chiếu ngày công của phiên"}</td></tr>
            <tr><td>Độ phủ kỳ lương</td><td>Đối soát tại kỳ lương</td><td>Nguồn công theo ngày đã công bố</td></tr>
          </tbody>
        </table>
      </TableScroll>
      {data.results.items.length ? <TableScroll label="Kết quả công đã chốt">
        <table className="ws-period-table">
          <thead><tr>{["Nhân viên","Ngày công / Ca","Kết quả","Giờ vào","Giờ ra","Nguồn đã ghim"].map(name => <th key={name} scope="col">{name}</th>)}</tr></thead>
          <tbody>{data.results.items.map(row => <tr key={row.employeeId+"/"+row.workDate+"/"+row.slot}>
            <td>{row.employeeName}<small>{row.employeeCode}</small></td>
            <td>{date(row.workDate)}<small>{label(row.slot)}</small></td>
            <td>{label(row.outcome.presence)}<small>{label(row.outcome.completion)}</small>
              {row.outcome.coveringReason && <small>{label(row.outcome.coveringReason)}</small>}</td>
            <td title={row.outcome.checkIn ?? undefined}>{publicationTime(row.outcome.checkIn,row.outcome.timezone)}</td>
            <td title={row.outcome.checkOut ?? undefined}>{publicationTime(row.outcome.checkOut,row.outcome.timezone)}</td>
            <td>{row.source.type === "CORRECTED" ? "Hiệu chỉnh" : row.source.type === "LEGACY" ? "Bản công cũ" : "Gốc"}
              {row.source.runId ? ` · Phiên tính #${row.source.runId}` : ` · Kết quả #${row.source.resultId}`}
              <small>Lịch #{row.source.scheduleId} · Phiên ca #{row.source.revisionId}</small></td>
          </tr>)}</tbody>
        </table>
      </TableScroll> : <EmptyState title="Phiên này không có kết quả theo ca" description="Xem phạm vi ngày công ở bảng tổng hợp hoặc chọn phiên khác trong lịch sử." />}
      {data.results.total > data.results.size && <Pagination label="Phân trang kết quả đã chốt"
        onPrevious={page>0 ? () => turn(page-1) : undefined}
        onNext={(page+1)*data.results.size<data.results.total ? () => turn(page+1) : undefined}>
        {data.results.total} kết quả · Trang {page+1}
      </Pagination>}
    </>}
  </>;
}
