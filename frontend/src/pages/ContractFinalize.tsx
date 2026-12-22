import { useEffect, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { ApiRequestError, errorMessage } from "../api/client";
import { decideContract, finalizeContract, type Contract } from "../api/contracts";
import { Alert, Modal } from "../components/Common";
import { formatDate } from "../utils/format";
import { statuses, types } from "./contractView";

type Command = "finalize" | "return-to-draft" | "cancel";

export default function ContractActions({ item }: { item: Contract }) {
  const action = item.finalization;
  return <>
    {action?.blocker && <Alert type="warning">{action.blocker}</Alert>}
    {action?.version != null && action.expectedStatus && !action.blocker &&
      <Confirmation item={item} command="finalize" version={action.version} target={action.expectedStatus} />}
    {item.actions?.returnVersion != null &&
      <Confirmation item={item} command="return-to-draft" version={item.actions.returnVersion} target="DRAFT" />}
    {item.actions?.cancelVersion != null &&
      <Confirmation item={item} command="cancel" version={item.actions.cancelVersion} target="CANCELLED" />}
  </>;
}

function Confirmation({ item, command, version, target }: {
  item: Contract; command: Command; version: number; target: Contract["status"];
}) {
  const finalize = command === "finalize";
  const cancel = command === "cancel";
  const label = finalize ? "Chốt hợp đồng" : cancel ? "Hủy hợp đồng" : "Trả về bản nháp";
  const description = finalize ? "Sau khi chốt, số hợp đồng sẽ bị khóa."
    : cancel ? "Hợp đồng đã hủy không thể khôi phục. Số hợp đồng sẽ không được sử dụng lại."
    : "Hợp đồng sẽ ngừng hiển thị cho nhân viên và phải chốt lại sau khi sửa. Số hợp đồng vẫn bị khóa.";
  const [reason, setReason] = useState("");
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const [confirmed, confirm] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");
  const busy = useRef(false);
  const mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  const source = item.status === "DRAFT" ? item.renewal : undefined;
  const gap = source ? (Date.parse(item.startDate) - Date.parse(source.suggestedStart)) / 86400000 : 0;
  const reload = (state = {}) => navigate("/contracts/" + item.id, { replace: true, state });
  function close() {
    if (busy.current) return;
    if (error) reload();
    else {
      setReason("");
      confirm(false);
      setOpen(false);
    }
  }

  async function submit() {
    if (!confirmed || busy.current || error || (!finalize && !reason.trim())) return;
    busy.current = true;
    setPending(true);
    try {
      if (finalize) await finalizeContract(item.id, version);
      else await decideContract(item.id, command, version, reason);
      if (mounted.current) reload({ contractMessage: finalize ? "Đã chốt hợp đồng."
        : cancel ? "Đã hủy hợp đồng." : "Đã trả hợp đồng về bản nháp." });
    } catch (reason) {
      if (!mounted.current) return;
      const status = reason instanceof ApiRequestError ? reason.status : 0;
      if (status === 409) return reload({ conflict: true });
      setError(!status || status >= 500 || status === 408
        ? "Chưa xác định được kết quả. Hãy tải lại hợp đồng để kiểm tra trước khi thao tác lại."
        : errorMessage(reason));
      setPending(false);
      busy.current = false;
    }
  }

  return <>
    <button className={finalize ? "button button-primary" : "button button-secondary"}
      onClick={() => setOpen(true)}>{label}</button>
    {open && <Modal containerClassName="contract-draft" title={"Xác nhận " + label.toLowerCase()}
      description={description} onClose={close}>
      <div className="modal-form" aria-busy={pending}>
        <div className="contract-panels"><dl>
          <div><dt>Số hợp đồng</dt><dd><strong>{item.code}</strong></dd></div>
          <div><dt>Nhân viên</dt><dd>{item.employeeName
            ? item.employeeName + " · " + item.employeeCode : "Thông tin ngoài phạm vi được xem"}</dd></div>
          <div><dt>Loại hợp đồng</dt><dd>{types[item.type]}</dd></div>
          <div><dt>Ngày ký</dt><dd>{formatDate(item.signedDate)}</dd></div>
          <div className="contract-period"><dt>Thời hạn</dt><dd>{formatDate(item.startDate)} – {item.endDate ? formatDate(item.endDate) : "Không xác định thời hạn"}</dd></div>
          {source && <div className="contract-period"><dt>Hợp đồng nguồn</dt><dd>{source.sourceCode} · đến {formatDate(source.effectiveEnd)}</dd></div>}
          <div><dt>Trạng thái hiện tại</dt><dd>{statuses[item.status]}</dd></div>
          <div><dt>Trạng thái dự kiến{finalize && item.finalization && " ngày " + formatDate(item.finalization.businessDate)}</dt>
            <dd><span className={"badge contract-" + target}>{statuses[target]}</span></dd></div>
        </dl></div>
        {gap > 0 && <Alert type="warning">Có khoảng trống {gap} ngày giữa hai hợp đồng.</Alert>}
        {!finalize && !error && <label>Lý do *
          <textarea name="reason" required maxLength={2000} rows={3} disabled={pending} value={reason}
            onChange={e => { setReason(e.target.value); confirm(false); }} />
        </label>}
        {error ? <Alert>{error}</Alert> : <label className="finalize-check">
          <input type="checkbox" checked={confirmed} disabled={pending} onChange={e => confirm(e.target.checked)} />
          Tôi đã kiểm tra nội dung và xác nhận {label.toLowerCase()}.
        </label>}
        <div className="modal-footer">
          <button className="button button-secondary" disabled={pending} onClick={close}>{error ? "Tải lại hợp đồng" : "Quay lại"}</button>
          {!error && <button className="button button-primary" disabled={!confirmed || pending || (!finalize && !reason.trim())} onClick={submit}>
            {pending ? "Đang xử lý…" : finalize ? "Xác nhận chốt" : cancel ? "Xác nhận hủy" : "Xác nhận trả về nháp"}</button>}
        </div>
      </div>
    </Modal>}
  </>;
}
