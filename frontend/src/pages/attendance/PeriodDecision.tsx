import { useRef,useState } from "react";
import { Alert,Modal } from "../../components/Common";
import { ApiRequestError } from "../../api/client";
import { timestamp } from "../../utils/localDateTime";
import { date,label } from "../my-attendance/format";
import { message,post,useData } from "../my-attendance/data";
import { canPublish } from "./periodRules";
import { currentReadiness,periodRoot,type PeriodItem,type Readiness } from "./periodData";

export function PeriodDecision({item,action,timezone,close,refresh,saved}:{
  item:PeriodItem;action:"finalize"|"reopen";timezone:string;close:()=>void;refresh:()=>void;saved:(text:string)=>void;
}) {
  const [busy,setBusy] = useState(false);
  const [error,fail] = useState("");
  const [needsRefresh,requireRefresh] = useState(false);
  const lock = useRef(false);
  const period = item.period;
  const root = periodRoot+"/"+period.id;
  const workspace = useData<PeriodItem>(root+"/workspace");
  const readiness = useData<Readiness>(action==="finalize" ? root+"/finalization-readiness" : null);
  const latest = workspace.data;
  const current = latest?.period.version===period.version && latest.period.state===period.state;
  const ready = currentReadiness(period,readiness.data);
  const reopening = action==="reopen";
  const allowed = current && !needsRefresh && (reopening ? latest?.canReopen : latest?.canFinalize && ready && canPublish(period,ready));
  const sequence = period.currentFinalizedVersionNo;
  const title = reopening ? "Mở lại kỳ công" : sequence ? "Chốt lại kỳ công" : "Chốt kỳ công";
  const dismiss = () => {if (!lock.current) close();};
  return <Modal title={title} containerClassName="am-manual-dialog" onClose={dismiss}>
    <div className="am-manual-body">
      <dl className="ws-publication-pair ws-publication-facts">
        <div><dt>Kỳ công</dt><dd>#{period.id} · {item.cycle.code}</dd></div>
        <div><dt>Trạng thái hiện tại</dt><dd>{label(period.state)}</dd></div>
        <div><dt>Khoảng ngày</dt><dd>{date(period.startDate)} – {date(period.endDate)}</dd></div>
        <div><dt>{reopening ? "Phiên đã công bố" : "Phiên sẽ công bố"}</dt><dd>{reopening ? sequence : (sequence ?? 0)+1}</dd></div>
      </dl>
      {workspace.state}{readiness.state}
      {latest && !current && <Alert>Kỳ đã thay đổi. Tải lại để kiểm tra phiên hiện hành.</Alert>}
      {latest?.reopenBlocker && <Alert type="warning">{latest.reopenBlocker}</Alert>}
      {ready && <Alert type={ready.ready ? "success" : "warning"}>
        {ready.ready ? "Đủ điều kiện chốt" : "Chưa đủ điều kiện chốt"} · {ready.employeeCount} nhân viên · {timestamp(ready.observedAt,timezone)}
      </Alert>}
      {current && <p>{allowed ? "Máy chủ đã kiểm quyền trên toàn phạm vi kỳ. Quyền và dữ liệu được kiểm lại khi ghi."
        : "Thao tác hiện chưa đủ điều kiện thực hiện."}</p>}
      <Alert type="info">{reopening
        ? "Kỳ chuyển sang Đã mở lại. Các phiên đã công bố được giữ và kỳ cần rà soát lại trước lần chốt tiếp theo."
        : `Ghi chính thức phiên ${(sequence ?? 0)+1}. Nhật ký lưu người chốt, thời điểm và lý do.`}</Alert>
      <form onSubmit={async event => {
        event.preventDefault();
        if (lock.current || !allowed) return;
        const reason = String(new FormData(event.currentTarget).get("reason") ?? "").trim();
        if (!reason) {fail("Cần nhập lý do.");return;}
        lock.current=true;
        setBusy(true);fail("");
        try {
          const receipt = await post<{currentFinalizedVersionNo:number;employeeCount?:number}>(root+"/"+action,{
            expectedVersion:period.version,reason,
          });
          saved(reopening ? `Đã mở lại kỳ #${period.id}. Phiên ${receipt.currentFinalizedVersionNo} vẫn được lưu.`
            : `Đã chốt kỳ #${period.id} · Phiên ${receipt.currentFinalizedVersionNo} · ${receipt.employeeCount} nhân viên.`);
        } catch (error) {
          const status = error instanceof ApiRequestError ? error.status : 0;
          requireRefresh(status===0 || status===403 || status===409 || status>=500);
          fail(message(error));
        } finally {
          setBusy(false);
          lock.current=false;
        }
      }}>
        <label>{reopening ? "Lý do mở lại" : "Lý do chốt kỳ"}
          <textarea name="reason" required maxLength={2000} rows={2} disabled={busy || needsRefresh}
            onChange={() => {if (error) fail("");}} />
        </label>
        {error && <Alert>{error}</Alert>}
        <footer className="am-navigation">
          <button type="button" data-cancel className="button button-secondary" disabled={busy} onClick={dismiss}>Đóng</button>
          {(needsRefresh || latest && !current || ready && !ready.ready) && <button type="button"
            className="button button-secondary" onClick={refresh}>Tải lại kỳ</button>}
          <button className="button button-primary" disabled={busy || !allowed}>
            {busy ? "Đang lưu…" : reopening ? "Xác nhận mở lại" : "Xác nhận chốt kỳ"}
          </button>
        </footer>
      </form>
    </div>
  </Modal>;
}
