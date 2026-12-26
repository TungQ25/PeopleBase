import { useState } from "react";
import { contractHistory, type ContractEvent } from "../api/contracts";
import { Alert, EmptyState, Pagination } from "../components/Common";
import { formatDate } from "../utils/format";
import { statuses, types, useContracts } from "./contractView";
import { changedTerms, eventLabels, eventTime, evidenceLabels } from "./contractHistory";

const fields = { code: "Số hợp đồng", type: "Loại hợp đồng", status: "Trạng thái", signedDate: "Ngày ký",
  startDate: "Ngày bắt đầu", endDate: "Ngày kết thúc thỏa thuận", terminationDate: "Ngày chấm dứt" };

function value(terms: ContractEvent["after"], field: keyof typeof fields) {
  const item = terms?.[field];
  if (item == null) return "—";
  if (field === "type") return types[item as keyof typeof types];
  if (field === "status") return statuses[item as keyof typeof statuses];
  return field === "code" ? item : formatDate(item);
}

export default function ContractEventHistory({ id }: { id: string }) {
  const [cursors, setCursors] = useState<string[]>([]);
  const { data, state } = useContracts(contractHistory, id + "/" + (cursors.at(-1) ?? ""));
  return <section className="panel contract-event-history" aria-labelledby="contract-events-title">
    <h2 id="contract-events-title">Lịch sử sự kiện</h2>
    <p>Thứ tự bản ghi mới nhất trước. Thời điểm ghi nhận hiển thị theo UTC, tách với ngày hiệu lực.</p>
    {state}
    {data && <>
      {data.warnings.map(warning => <Alert type="warning" key={warning}>{evidenceLabels[warning] ?? "Chưa đủ chứng cứ lịch sử."}</Alert>)}
      {!data.items.length && <EmptyState title="Chưa có sự kiện kiểm toán được ghi nhận" description="Không dựng lịch sử từ trạng thái hiện tại." />}
      <ol className="contract-events">{data.items.map(event => <li key={event.id}>
        <h3>{eventLabels[event.action] ?? eventLabels.UNKNOWN}</h3>
        <p><time dateTime={event.occurredAt}>{eventTime(event.occurredAt)} UTC</time>{" · "}{event.actor ?? "Chưa rõ người thực hiện"}</p>
        {event.reason && <p className="contract-event-reason">Lý do: {event.reason}</p>}
        {event.warnings.map(warning => <p className="contract-warning" key={warning}>{evidenceLabels[warning] ?? "Chưa đủ chứng cứ cho sự kiện."}</p>)}
        {(event.before || event.after) && <details><summary>Dữ liệu thay đổi</summary>
          <dl>{changedTerms(event).map(field => <div key={field}>
            <dt>{fields[field]}</dt><dd><span>Trước: {value(event.before, field)}</span><span>Sau: {value(event.after, field)}</span></dd>
          </div>)}</dl>
          {!changedTerms(event).length && <p>Các trường nghiệp vụ được hiển thị không thay đổi.</p>}
        </details>}
      </li>)}</ol>
      {(cursors.length > 0 || data.nextCursor) && <Pagination
        onPrevious={cursors.length ? () => setCursors(cursors.slice(0, -1)) : undefined}
        onNext={data.nextCursor ? () => setCursors([...cursors, data.nextCursor!]) : undefined}>
        Trang {cursors.length + 1}
      </Pagination>}
    </>}
  </section>;
}
