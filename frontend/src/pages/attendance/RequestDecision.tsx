import type { ReactNode } from "react";
import { Alert, Modal } from "../../components/Common";
import { useRequestMutation } from "./requestMutation";

type Action = { value:string; label:string; primary?:boolean };

export function RequestDecision<T>({title,children,actions,endpoint,operationKey,version,close,refresh,saved}:{
  title:string;children:ReactNode;actions:Action[];endpoint:string;operationKey:"operation"|"action";version:number;
  close:()=>void;refresh:()=>void;saved:(receipt:T)=>void;
}) {
  const command = useRequestMutation();
  const dismiss = () => {if (command.canClose()) close();};
  return <Modal title={title} containerClassName="am-manual-dialog" onClose={dismiss}>
    <div className="am-manual-body">
      {children}
      <form onSubmit={event => {
        event.preventDefault();
        const button = (event.nativeEvent as SubmitEvent).submitter as HTMLButtonElement | null;
        const operation = button?.value;
        if (!actions.some(item => item.value === operation)) return;
        const reason = String(new FormData(event.currentTarget).get("reason") ?? "").trim();
        if (!reason) {command.fail("Cần nhập lý do xử lý.");return;}
        void command.send<T>(endpoint,{[operationKey]:operation,expectedVersion:version,reason},saved);
      }}>
        {actions.length > 0 && <label>Lý do xử lý
          <textarea name="reason" required maxLength={2000} rows={2} disabled={command.busy || command.conflict || command.retryOnly}
            onChange={() => {if (command.error) command.fail("");}} />
        </label>}
        {command.error && <Alert>{command.error}</Alert>}
        {command.retryOnly && <p>Kết quả thao tác chưa xác định. Gửi lại cùng thao tác để nhận biên nhận.</p>}
        <footer className="am-navigation">
          <button type="button" className="button button-secondary" data-cancel disabled={command.busy} onClick={dismiss}>Đóng</button>
          {command.conflict && <button type="button" className="button button-secondary" onClick={() => {command.reset();refresh();}}>Tải lại đơn</button>}
          {command.retryOnly && <button type="button" className="button button-primary" disabled={command.busy}
            onClick={() => void command.retry(saved)}>Gửi lại thao tác</button>}
          {!command.retryOnly && actions.map(action => <button key={action.value} value={action.value}
            className={"button button-" + (action.primary ? "primary" : "secondary")} disabled={command.busy || command.conflict}>{action.label}</button>)}
        </footer>
      </form>
    </div>
  </Modal>;
}
