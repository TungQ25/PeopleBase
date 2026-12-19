import { useState } from "react";
import { Alert,Modal } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { label } from "../my-attendance/format";
import { message,useData } from "../my-attendance/data";
import { reconcileDates,type Period } from "./periodRules";
import { periodRoot,type Queued,type ReconciliationPreview } from "./periodData";
import { useRequestMutation } from "./requestMutation";

export function BulkPeriod({period,cycle,businessDate,close,reload,saved}:{
  period:Period;cycle:string;businessDate:string;close:()=>void;reload:()=>void;saved:(receipt:Queued,key:string)=>void;
}) {
  const [from,setFrom] = useState(period.startDate);
  const initialLast = period.endDate > businessDate ? businessDate : period.endDate;
  const [last,setLast] = useState(initialLast);
  const command = useRequestMutation();
  const locked = command.busy || command.conflict || command.retryOnly;
  let dates:{from:string;to:string}|undefined;
  let invalid = "";
  try {dates = reconcileDates(period,from,last,businessDate);}
  catch (error) {invalid = message(error);}
  const root = periodRoot+"/"+period.id;
  const result = useData<ReconciliationPreview>(dates ? root+"/reconciliation-preview?"+
    new URLSearchParams({...dates,expectedVersion:String(period.version)}) : null);
  const data = result.data;
  const dismiss = () => {if (command.canClose()) close();};
  return <Modal title="Tính lại hàng loạt" containerClassName="am-manual-dialog" onClose={dismiss}>
    <div className="am-manual-body">
      <p>Kỳ #{period.id} · {cycle} · {label(period.state)}</p>
      <form onSubmit={event => {
        event.preventDefault();
        if (locked || !data || !dates) return;
        const reason = String(new FormData(event.currentTarget).get("reason") ?? "").trim();
        if (!reason) {command.fail("Cần nhập lý do tính lại.");return;}
        void command.send<Queued>(root+"/reconcile",{...dates,reason,expectedVersion:period.version},saved);
      }}>
        <fieldset disabled={locked} onChange={() => {if (command.error) command.fail("");}}>
          <div className="ws-period-batch-dates">
            <label>Từ ngày<DateTimeField defaultValue={period.startDate} required onValue={setFrom}/></label>
            <label>Đến hết ngày<DateTimeField defaultValue={initialLast} required onValue={setLast}/></label>
          </div>
          <label>Lý do tính lại<textarea name="reason" required maxLength={2000} rows={2} /></label>
        </fieldset>
        {invalid && <Alert type="warning">{invalid}</Alert>}
        {result.state}
        {data && <dl className="ws-period-facts">
          <div><dt>Lịch áp dụng</dt><dd>{data.schedules.map(s => s.name+" · #"+s.id).join(", ")}</dd></div>
          <div><dt>Nhân viên thuộc phạm vi</dt><dd>{data.employeeCount}</dd></div>
          <div><dt>Ngày công dự kiến</dt><dd>{data.employeeDayCount}</dd></div>
        </dl>}
        <Alert type="info">Máy chủ dùng lịch, lượt công và hiệu chỉnh có hiệu lực. Tác vụ được xếp hàng theo ngày công. Các phiên đã chốt được giữ trong lịch sử.</Alert>
        {command.error && <Alert>{command.error}</Alert>}
        {command.retryOnly && <p>Kết quả gửi chưa xác định. Gửi lại cùng mã yêu cầu để nhận biên nhận.</p>}
        <footer className="am-navigation">
          <button type="button" data-cancel className="button button-secondary" disabled={command.busy} onClick={dismiss}>Đóng</button>
          {command.conflict && <button type="button" className="button button-secondary" onClick={reload}>Tải lại kỳ</button>}
          {command.retryOnly ? <button type="button" className="button button-primary" disabled={command.busy}
            onClick={() => void command.retry(saved)}>Gửi lại yêu cầu</button>
            : <button className="button button-primary" disabled={locked || !data}>{command.busy ? "Đang xếp hàng…" : "Xếp hàng tính lại"}</button>}
        </footer>
      </form>
    </div>
  </Modal>;
}
