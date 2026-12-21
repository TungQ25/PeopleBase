import { useState } from "react";
import { Alert,Modal,Pagination } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { date,label,time } from "../my-attendance/format";
import { message,useData } from "../my-attendance/data";
import { eventInstant,type Page } from "./attendanceDayData";
import { missingRoot,type RequestPerson } from "./requestData";
import { useRequestMutation } from "./requestMutation";

type Shift = {scheduledShiftId:number;slot:string;startTime:string;endTime:string;
  checkinFrom:string;checkinTo:string;checkoutFrom:string;checkoutTo:string;
  events:{eventType:string;available:boolean;reason:string|null}[]};
type Options = {timezone:string|null;cutoffDate:string|null;sourceCorrectionId:number|null;blockers:string[];shifts:Shift[]};
type Receipt = {requestId:number};

export function CreateMissingRequest({initialDate,close,saved}:{initialDate:string;close:()=>void;saved:(text:string)=>void}) {
  const [day,setDay] = useState(initialDate);
  const [employee,choose] = useState<RequestPerson>();
  const [search,find] = useState("");
  const [page,turn] = useState(0);
  const [shiftId,setShift] = useState("");
  const [event,setEvent] = useState("");
  const [attempt,refresh] = useState(0);
  const command = useRequestMutation();
  const blocked = command.busy || command.retryOnly || command.conflict;
  const people = useData<Page<RequestPerson>>(day ? missingRoot+"/on-behalf-targets?"+new URLSearchParams({workDate:day,search,page:String(page)}) : null);
  const endpoint = employee && missingRoot + "/employees/" + employee.id;
  const options = useData<Options>(endpoint && day ? endpoint+"/on-behalf-options?"+new URLSearchParams({workDate:day}) : null,attempt);
  const data = options.data;
  const shift = data?.shifts.find(item => String(item.scheduledShiftId) === shiftId);
  const available = shift?.events.filter(item => item.available) ?? [];
  const eventType = event || available[0]?.eventType || "";
  const window = shift && eventType && (eventType === "CHECK_IN" ? [shift.checkinFrom,shift.checkinTo] : [shift.checkoutFrom,shift.checkoutTo]);
  const eligible = !!data && data.blockers.length === 0 && !!data.timezone && !!window;
  const dismiss = () => {if (command.canClose()) close();};
  const complete = (receipt:Receipt) => {
    saved(`Đã tạo thay đơn #${receipt.requestId}. Đơn đang chờ người có thẩm quyền khác duyệt.`);
    close();
  };
  return <Modal title="Tạo thay đơn bổ sung chấm công" containerClassName="am-manual-dialog" onClose={dismiss}>
    <div className="am-manual-body">
      <label>Ngày công<DateTimeField defaultValue={initialDate} required disabled={blocked} onValue={value => {
        setDay(value);choose(undefined);turn(0);setShift("");setEvent("");
      }} /></label>
      <form className="am-search" onSubmit={event => {
        event.preventDefault();find(String(new FormData(event.currentTarget).get("search") ?? "").trim());turn(0);
      }}>
        <label>Tìm nhân viên<input type="search" name="search" maxLength={150} placeholder="Tên hoặc mã nhân viên" disabled={blocked || !day}/></label>
        <button className="button button-secondary" disabled={blocked || !day}>Tìm</button>
      </form>
      {people.state}
      <label>Nhân viên
        <select value={employee?.id ?? ""} disabled={blocked || !people.data} onChange={event => {
          choose(people.data?.items.find(item => String(item.id) === event.target.value));setShift("");setEvent("");
        }}>
          <option value="">Chọn nhân viên trong phạm vi được phép</option>
          {employee && !people.data?.items.some(item => item.id === employee.id) &&
            <option value={employee.id}>{employee.name} · {employee.code}</option>}
          {people.data?.items.map(item => <option key={item.id} value={item.id}>{item.name} · {item.code}</option>)}
        </select>
      </label>
      {people.data && (page > 0 || people.data.total > people.data.size) && <Pagination label="Phân trang nhân viên tạo thay"
        onPrevious={!blocked && page > 0 ? () => turn(page-1) : undefined}
        onNext={!blocked && (page+1)*people.data.size < people.data.total ? () => turn(page+1) : undefined}>{people.data.total} nhân viên</Pagination>}
      {options.state}
      {data?.blockers.map(text => <Alert key={text} type="warning">{text}</Alert>)}
      <form onSubmit={event => {
        event.preventDefault();
        if (blocked || !eligible || !endpoint || !data?.timezone || !shift) return;
        const form = new FormData(event.currentTarget);
        const reason = String(form.get("reason") ?? "").trim();
        const evidenceAssetId = Number(form.get("asset"));
        const receivedDay = String(form.get("receivedDay") ?? "");
        try {
          if (!reason) throw new Error("Cần nhập lý do đề nghị.");
          if (!Number.isSafeInteger(evidenceAssetId) || evidenceAssetId < 1) throw new Error("Mã minh chứng phải là số nguyên dương.");
          const proposedEventAt = eventInstant(day,String(form.get("clock")),data.timezone);
          const receivedAt = eventInstant(receivedDay,String(form.get("receivedTime")),data.timezone);
          if (+new Date(receivedAt) < +new Date(proposedEventAt)) throw new Error("Thời điểm tiếp nhận phải từ giờ đề nghị trở đi.");
          if (data.cutoffDate && receivedDay > data.cutoffDate) throw new Error("Thời điểm tiếp nhận đã quá hạn theo ngày công.");
          void command.send<Receipt>(endpoint,{request:{scheduledShiftId:shift.scheduledShiftId,sourceCorrectionId:data.sourceCorrectionId,
            eventType,proposedEventAt,reason},receivedAt,evidenceAssetId},complete,true);
        } catch (error) {command.fail(message(error));}
      }}>
        <fieldset disabled={blocked} onChange={() => {if (command.error) command.fail("");}}>
          <label>Ca làm việc<select value={shiftId} required disabled={!data?.shifts.length} onChange={event => {setShift(event.target.value);setEvent("");}}>
            <option value="">Chọn ca đã lưu</option>
            {data?.shifts.map(item => <option key={item.scheduledShiftId} value={item.scheduledShiftId}>
              {label(item.slot)} · {time(item.startTime)}–{time(item.endTime)}</option>)}
          </select></label>
          <div className="am-request-facts">
            <label>Lượt cần bổ sung<select required value={eventType} disabled={!available.length} onChange={e => setEvent(e.target.value)}>
              {!available.length && <option value="">Chưa có lượt phù hợp</option>}
              {shift?.events.map(item => <option key={item.eventType} value={item.eventType} disabled={!item.available}>{label(item.eventType)}</option>)}
            </select></label>
            <label>Giờ đề nghị<DateTimeField key={day+shiftId+eventType} kind="time" name="clock" required disabled={!eligible}/></label>
          </div>
          {window && <p>Cửa sổ hợp lệ {time(window[0])}–{time(window[1])} · {data?.timezone}</p>}
          {shift?.events.filter(item => !item.available).map(item => <p key={item.eventType}>{label(item.eventType)} · {item.reason}</p>)}
          <label>Nguồn yêu cầu<input readOnly value="HR tiếp nhận qua kênh chính thức" /></label>
          <div className="am-request-facts">
            <label>Ngày thực nhận<DateTimeField name="receivedDay" required /></label>
            <label>Giờ thực nhận<DateTimeField kind="time" name="receivedTime" required /></label>
          </div>
          <label>Lý do đề nghị<textarea name="reason" required maxLength={2000} rows={2} /></label>
          <label>Mã minh chứng chấm công đã lưu<input name="asset" type="number" min={1} step={1} max={Number.MAX_SAFE_INTEGER} required /></label>
        </fieldset>
        <Alert type="info">Dùng ngày giờ thực nhận{data?.cutoffDate ? ` trong hạn đến hết ${date(data.cutoffDate)}` : ""}. Với nhân viên đã nghỉ việc, ngày công phải đến hết ngày làm việc cuối. Người tạo thay không được tự duyệt.</Alert>
        {command.error && <Alert>{command.error}</Alert>}
        <footer className="am-navigation">
          <button type="button" data-cancel className="button button-secondary" disabled={command.busy} onClick={dismiss}>Đóng</button>
          {command.conflict && <button type="button" className="button button-secondary" onClick={() => {command.reset();refresh(value => value+1);}}>Kiểm tra lại ca</button>}
          {command.retryOnly ? <button type="button" className="button button-primary" disabled={command.busy} onClick={() => void command.retry(complete)}>Gửi lại cùng đơn</button>
            : <button className="button button-primary" disabled={blocked || !eligible}>{command.busy ? "Đang tạo…" : "Tạo đơn"}</button>}
        </footer>
      </form>
    </div>
  </Modal>;
}
