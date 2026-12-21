import { useState } from "react";
import { Alert } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import { RequestQueue } from "./RequestQueue";
import { RequestDecision } from "./RequestDecision";
import { requestStatus,type RequestRow } from "./requestData";

type Action = "APPROVE" | "REJECT";
type Change = {
  id:number;oldDeviceId:number|null;newDeviceId:number;status:string;version:number;
  submittedAt:string|null;decidedAt:string|null;
};
type Review = {
  request:Change;reason:string;decisionReason:string|null;applied:boolean;decisionActorId:number|null;
  appliedAt:string|null;actions:Action[];approvalBlocker:string|null;
};
const root = "/api/attendance/device-change-requests";
const deviceRef = (id:number|null) => id == null ? "Chưa có" : "Mã •••• " + String(id).slice(-4);

export function Devices({revision,saved}:{revision:number;saved:(text:string)=>void}) {
  const [selected,select] = useState<{row:RequestRow;timezone:string}>();
  return <>
    <RequestQueue path={root+"/queue"} title="Danh sách đơn đổi thiết bị" revision={revision}
      statuses={["PENDING","APPROVED","REJECTED","CANCELLED"]} headers={["Mã đơn","Nhân viên","Thiết bị cũ / mới","Trạng thái","Thao tác"]}
      render={(row,timezone) => <>
        <td><strong>#{row.id}</strong>{row.submittedAt && <small>{timestamp(row.submittedAt,timezone)}</small>}</td>
        <td>{row.employee.name}<small>{row.employee.code}{row.department ? " · "+row.department.name : ""}</small></td>
        <td>{deviceRef(row.oldDeviceId)} → {deviceRef(row.newDeviceId)}</td>
        <td>{requestStatus(row.status)}</td>
        <td><button className="text-button" onClick={() => select({row,timezone})}>Xem đơn</button></td>
      </>} />
    {selected && <DeviceDetail key={selected.row.id} {...selected} revision={revision} close={() => select(undefined)} saved={saved} />}
  </>;
}

function DeviceDetail({row,timezone,revision,close,saved}:{
  row:RequestRow;timezone:string;revision:number;close:()=>void;saved:(text:string)=>void;
}) {
  const [attempt,refresh] = useState(0);
  const endpoint = root + "/" + row.id;
  const {data,state} = useData<Review>(endpoint + "/review",revision+attempt);
  const request = data?.request;
  return <RequestDecision<Change> title={"Xét đơn đổi thiết bị #" + row.id} close={close}
    endpoint={endpoint+"/commands"} operationKey="action" version={request?.version ?? 0} refresh={() => refresh(value => value+1)}
    actions={(data?.actions ?? []).map(value => ({value,label:value === "APPROVE" ? "Duyệt đổi thiết bị" : "Từ chối đơn",primary:value === "APPROVE"}))}
    saved={receipt => saved(`Đơn đổi thiết bị #${row.id} · ${requestStatus(receipt.status)}.`)}>
    {state}
    {request && data && <>
      <dl className="am-request-facts">
        <div><dt>Nhân viên</dt><dd>{row.employee.name} · {row.employee.code}</dd></div>
        <div><dt>Trạng thái</dt><dd>{requestStatus(request.status)}</dd></div>
        <div><dt>Thiết bị cũ</dt><dd>{deviceRef(request.oldDeviceId)}</dd></div>
        <div><dt>Thiết bị mới</dt><dd>{deviceRef(request.newDeviceId)}</dd></div>
        <div><dt>Thời điểm gửi</dt><dd>{request.submittedAt ? timestamp(request.submittedAt,timezone) : "—"}</dd></div>
        <div><dt>Lý do đề nghị</dt><dd>{data.reason}</dd></div>
        {request.decidedAt && <div><dt>Quyết định</dt><dd>{timestamp(request.decidedAt,timezone)}
          {data.decisionActorId ? " · Tài khoản #"+data.decisionActorId : ""}</dd></div>}
        {data.decisionReason && <div><dt>Lý do quyết định</dt><dd>{data.decisionReason}</dd></div>}
      </dl>
      {data.approvalBlocker && <Alert type="warning">{data.approvalBlocker}</Alert>}
      {request.status === "PENDING" && <Alert type="info">Duyệt sẽ thu hồi thiết bị cũ nếu có và kích hoạt thiết bị mới trong cùng giao dịch.</Alert>}
      {data.applied && <Alert type="success">Đã áp dụng đổi thiết bị{data.appliedAt ? " · "+timestamp(data.appliedAt,timezone) : ""}.</Alert>}
      {request.status === "REJECTED" && <Alert type="info">Quyết định từ chối giữ nguyên thiết bị hiện hành.</Alert>}
    </>}
  </RequestDecision>;
}
