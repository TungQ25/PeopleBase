import { useEffect, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { ApiRequestError, errorMessage } from "../api/client";
import { finalizeContract, type Contract } from "../api/contracts";
import { Alert, Modal } from "../components/Common";
import { formatDate } from "../utils/format";
import { statuses, types } from "./contractView";

export default function ContractFinalize({ item }: { item: Contract }) {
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

  const action = item.finalization;
  if (!action) return null;
  if (action.blocker) return <Alert type="warning">{action.blocker}</Alert>;
  if (action.version == null || !action.expectedStatus) return null;
  const source = item.renewal;
  const gap = source ? (Date.parse(item.startDate) - Date.parse(source.suggestedStart)) / 86400000 : 0;
  const reload = (state = {}) => navigate("/contracts/" + item.id, { replace: true, state });
  function close() {
    if (busy.current) return;
    if (error) reload();
    else {
      confirm(false);
      setOpen(false);
    }
  }

  async function submit() {
    if (!confirmed || busy.current || error || action?.version == null) return;
    busy.current = true;
    setPending(true);
    try {
      await finalizeContract(item.id, action.version);
      if (mounted.current) reload({ finalized: true });
    } catch (reason) {
      if (!mounted.current) return;
      const status = reason instanceof ApiRequestError ? reason.status : 0;
      if (status === 409) return reload({ conflict: true });
      setError(!status || status >= 500 || status === 408
        ? "Chưa xác định được kết quả chốt. Hãy tải lại hợp đồng để kiểm tra trước khi thao tác lại."
        : errorMessage(reason));
      setPending(false);
      busy.current = false;
    }
  }

  return <>
    <button className="button button-primary" onClick={() => setOpen(true)}>Chốt hợp đồng</button>
    {open && <Modal containerClassName="contract-draft" title="Xác nhận chốt hợp đồng"
      description="Sau khi chốt, số hợp đồng sẽ bị khóa và không thể sửa bản nháp này." onClose={close}>
      <div className="modal-form" aria-busy={pending}>
        <div className="contract-panels"><dl>
          <div><dt>Số hợp đồng</dt><dd><strong>{item.code}</strong></dd></div>
          <div><dt>Nhân viên</dt><dd>{item.employeeName
            ? item.employeeName + " · " + item.employeeCode : "Thông tin ngoài phạm vi được xem"}</dd></div>
          <div><dt>Loại hợp đồng</dt><dd>{types[item.type]}</dd></div>
          <div><dt>Ngày ký</dt><dd>{formatDate(item.signedDate)}</dd></div>
          <div><dt>Thời hạn</dt><dd>{formatDate(item.startDate)} – {item.endDate ? formatDate(item.endDate) : "Không xác định thời hạn"}</dd></div>
          {source && <div><dt>Hợp đồng nguồn</dt><dd>{source.sourceCode} · đến {formatDate(source.effectiveEnd)}</dd></div>}
          <div><dt>Trạng thái dự kiến ngày {formatDate(action.businessDate)}</dt>
            <dd><span className={"badge contract-" + action.expectedStatus}>{statuses[action.expectedStatus]}</span></dd></div>
        </dl></div>
        {gap > 0 && <Alert type="warning">Có khoảng trống {gap} ngày giữa hai hợp đồng.</Alert>}
        {error ? <Alert>{error}</Alert> : <label className="finalize-check">
          <input type="checkbox" checked={confirmed} disabled={pending} onChange={e => confirm(e.target.checked)} />
          Tôi đã kiểm tra nội dung và xác nhận chốt hợp đồng này.
        </label>}
        <div className="modal-footer">
          <button className="button button-secondary" disabled={pending} onClick={close}>{error ? "Tải lại hợp đồng" : "Quay lại"}</button>
          {!error && <button className="button button-primary" disabled={!confirmed || pending} onClick={submit}>
            {pending ? "Đang chốt…" : "Xác nhận chốt"}</button>}
        </div>
      </div>
    </Modal>}
  </>;
}
