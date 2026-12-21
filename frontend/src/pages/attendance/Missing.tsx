import { useState } from "react";
import { Alert } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { timestamp } from "../../utils/localDateTime";
import { date, label } from "../my-attendance/format";
import { useData } from "../my-attendance/data";
import { useSourceTarget } from "../my-tasks/useSourceTarget";
import { RequestQueue } from "./RequestQueue";
import { RequestDecision } from "./RequestDecision";
import { missingRoot,requestStatus,type RequestRow } from "./requestData";
const actions = {APPROVE:"Duyệt đơn",REJECT:"Từ chối đơn",APPLY:"Áp dụng vào công",WITHDRAW:"Rút đơn tạo thay"};
const events:Record<string,string> = {
  RECEIVED:"Tiếp nhận",SUBMITTED:"Gửi đơn",APPROVED:"Đã duyệt",APPROVE:"Đã duyệt",
  REJECTED:"Đã từ chối",REJECT:"Đã từ chối",WITHDRAWN:"Đã rút",APPLIED:"Đã áp dụng vào công",
};
type Operation = keyof typeof actions;
type Detail = {
  request:{requestId:number;status:string;version:number;workDate:string;scheduledShiftId:number;eventType:string;
    proposedEventAt:string;receivedAt:string;submittedAt:string|null;intakeSource:string};
  requesterId:number;reason:string;evidenceAssetId:number|null;logId:number|null;runId:number|null;sourceType:string|null;
};
type Review = {
  detail:Detail;history:{events:{action:string;occurredAt:string;actorId:number|null;reason:string|null}[]};
  timezone:string;cutoffDate:string|null;periodId:number|null;periodState:string|null;applicationBlocker:string|null;actions:Operation[];
};
type Receipt = {requestId:number;status:string};

export function Missing({revision,saved}:{revision:number;saved:(text:string)=>void}) {
  const [selected,select] = useState<RequestRow>();
  const {params,target,closeTarget} = useSourceTarget();
  const linked = params.get("tab") === "missing" ? target : undefined;
  return <>
    <RequestQueue path={missingRoot+"/queue"} title="Danh sách đơn bổ sung chấm công"
      statuses={["PENDING","APPROVED","COMPLETED","REJECTED","CANCELLED"]} revision={revision}
      headers={["Mã đơn","Nhân viên / Ca","Lượt thiếu","Giờ đề nghị","Trạng thái","Thao tác"]}
      render={(row,timezone) => <>
        <td><strong>#{row.id}</strong>{row.submittedAt && <small>{timestamp(row.submittedAt,timezone)}</small>}</td>
        <td>{row.employee.name}<small>{row.employee.code} · {date(row.workDate)} · {label(row.slot)}</small></td>
        <td>{label(row.event)}</td>
        <td className="am-shift-time">{row.proposedAt ? timestamp(row.proposedAt,timezone).slice(-5) : "—"}</td>
        <td>{requestStatus(row.status,row.logId)}
          {row.status === "APPROVED" && !row.logId && <small>Chưa áp dụng</small>}</td>
        <td><button className="text-button" onClick={() => select(row)}>Xem đơn</button></td>
      </>} />
    <Alert type="warning">Đơn hợp lệ vẫn được duyệt khi kỳ đã chốt. Áp dụng lượt công cần kỳ được mở lại đúng thẩm quyền.</Alert>
    {linked ? <MissingReview key={linked.requestId} {...linked} revision={revision}
      close={closeTarget} saved={saved} /> : selected && <MissingReview key={selected.id}
      requestId={selected.id} employeeId={selected.employee.id} row={selected}
      revision={revision} close={() => select(undefined)} saved={saved} />}
  </>;
}

function MissingReview({requestId,employeeId,row,revision,close,saved}:{
  requestId:number;employeeId:number;row?:RequestRow;revision:number;close:()=>void;saved:(text:string)=>void;
}) {
  const { account } = useAuth();
  const [attempt,refresh] = useState(0);
  const result = useData<Review>(missingRoot + "/employees/" + employeeId + "/" + requestId + "/review",revision+attempt);
  const data = result.data;
  const detail = data?.detail;
  const request = detail?.request;
  const canReview = data?.actions ?? [];
  return <RequestDecision<Receipt> title={"Xét đơn bổ sung #" + requestId} close={close}
    endpoint={missingRoot+"/"+requestId+"/workflow"} operationKey="operation" version={request?.version ?? 0}
    refresh={() => refresh(value => value+1)}
    actions={canReview.map(value => ({value,label:actions[value],primary:value === "APPROVE" || value === "APPLY"}))}
    saved={receipt => saved(receipt.status === "COMPLETED" ? `Đơn #${requestId} đã áp dụng vào công.`
      : receipt.status === "APPROVED" ? `Đơn #${requestId} đã duyệt, đang chờ áp dụng.`
        : `Đơn #${requestId} · ${requestStatus(receipt.status)}.`)}>
    {result.state}
    {data && detail && request && <>
      <dl className="am-request-facts">
        <div><dt>Nhân viên</dt><dd>{row ? row.employee.name + " · " + row.employee.code : "#" + employeeId}</dd></div>
        <div><dt>Trạng thái đơn</dt><dd>{requestStatus(request.status,detail.logId)}</dd></div>
        <div><dt>Ngày công / Ca</dt><dd>{date(request.workDate)}{row?.slot && " · " + label(row.slot)} · #{request.scheduledShiftId}</dd></div>
        <div><dt>Lượt thiếu / Giờ đề nghị</dt><dd>{label(request.eventType)} · {timestamp(request.proposedEventAt,data.timezone)}</dd></div>
        <div><dt>Nguồn tiếp nhận</dt><dd>{request.intakeSource === "HR_ON_BEHALF" ? "Tạo thay qua kênh chính thức" : "Nhân viên tự gửi"} · Tài khoản #{detail.requesterId}</dd></div>
        <div><dt>Thời điểm thực nhận</dt><dd>{timestamp(request.receivedAt,data.timezone)}</dd></div>
        <div><dt>Thời điểm gửi</dt><dd>{request.submittedAt ? timestamp(request.submittedAt,data.timezone) : "—"}</dd></div>
        <div><dt>Hạn tiếp nhận theo ngày công</dt><dd>{date(data.cutoffDate)}</dd></div>
        <div><dt>Lý do đề nghị</dt><dd>{detail.reason}</dd></div>
        <div><dt>Minh chứng</dt><dd>{detail.evidenceAssetId ? "#"+detail.evidenceAssetId : "—"}</dd></div>
      </dl>
      {(detail.logId || ["PENDING","APPROVED"].includes(request.status)) &&
        <Alert type={detail.logId ? "success" : data.applicationBlocker ? "warning" : "info"}>
          {detail.logId ? `Đã áp dụng lượt #${detail.logId}${detail.runId ? ` · Phiên tính #${detail.runId} (${detail.sourceType === "CORRECTED" ? "Hiệu chỉnh" : "Gốc"})` : ""}.`
            : `${data.periodId ? "#" + data.periodId + " · " + label(data.periodState) + ". " : ""}${data.applicationBlocker ??
                (request.status === "APPROVED" ? "Đơn đã duyệt. Chọn áp dụng để ghi lượt công." : "Khi đủ điều kiện, duyệt đơn sẽ ghi lượt công và tính lại ngày công.")}`}
        </Alert>}
      {request.status === "PENDING" && (detail.requesterId === account?.accountId || employeeId === account?.employeeId) &&
        <p>Người gửi và nhân viên đứng tên đơn không được duyệt đơn này.</p>}
      {data.history.events.length > 0 && <div className="am-request-history">
        <h3>Lịch sử xử lý</h3>
        <ol className="am-log-history">{data.history.events.map(event => <li key={event.action}>
          <strong>{events[event.action] ?? event.action}</strong>
          <p>{timestamp(event.occurredAt,data.timezone)}{event.actorId ? " · Tài khoản #" + event.actorId : ""}</p>
          {event.reason && <p>{event.reason}</p>}
        </li>)}</ol>
      </div>}
    </>}
  </RequestDecision>;
}
