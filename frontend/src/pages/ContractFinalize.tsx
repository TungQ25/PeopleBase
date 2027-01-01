import { useEffect, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { ApiRequestError, errorMessage } from "../api/client";
import { activateContract, expireContract, decideContract, finalizeContract, terminateContract, type Contract } from "../api/contracts";
import { Alert, Modal } from "../components/Common";
import { formatDate } from "../utils/format";
import { statuses, types } from "./contractView";

type Command = "finalize" | "return-to-draft" | "cancel" | "terminate" | "activate" | "expire";

export default function ContractActions({ item }: { item: Contract }) {
  const action = item.finalization;
  return <>
    {action?.blocker && <Alert type="warning">{action.blocker}</Alert>}
    {item.activation?.blocker && <Alert type="warning">{item.activation.blocker}</Alert>}
    {item.expiration?.blocker && <Alert type="warning">{item.expiration.blocker}</Alert>}
    {item.expiration?.version != null && !item.expiration.blocker &&
      <Confirmation item={item} command="expire" version={item.expiration.version} target="EXPIRED" />}
    {item.activation?.version != null && !item.activation.blocker &&
      <Confirmation item={item} command="activate" version={item.activation.version} target="ACTIVE" />}
    {action?.version != null && action.expectedStatus && !action.blocker &&
      <Confirmation item={item} command="finalize" version={action.version} target={action.expectedStatus} />}
    {item.actions?.returnVersion != null &&
      <Confirmation item={item} command="return-to-draft" version={item.actions.returnVersion} target="DRAFT" />}
    {item.termination &&
      <Confirmation item={item} command="terminate" version={item.termination.version} target="TERMINATED" />}
    {item.actions?.cancelVersion != null &&
      <Confirmation item={item} command="cancel" version={item.actions.cancelVersion} target="CANCELLED" />}
  </>;
}

function Confirmation({ item, command, version, target }: {
  item: Contract; command: Command; version: number; target: Contract["status"];
}) {
  const finalize = command === "finalize";
  const cancel = command === "cancel";
  const activate = command === "activate";
  const expire = command === "expire";
  const termination = command === "terminate" ? item.termination : undefined;
  const label = expire ? "Xác nhận hết hạn hợp đồng" : activate ? "Kích hoạt hợp đồng" : termination ? "Chấm dứt hợp đồng"
    : finalize ? "Chốt hợp đồng" : cancel ? "Hủy hợp đồng" : "Trả về bản nháp";
  const description = expire ? "Ghi nhận hết hạn tự nhiên, giữ nguyên ngày kết thúc thỏa thuận."
    : activate ? "Giữ nguyên điều khoản và ngày bắt đầu đã chốt."
    : termination ? "Giữ nguyên ngày kết thúc theo thỏa thuận."
    : finalize ? "Sau khi chốt, số hợp đồng sẽ bị khóa."
    : cancel ? "Hợp đồng đã hủy không thể khôi phục. Số hợp đồng sẽ không được sử dụng lại."
    : "Hợp đồng sẽ ngừng hiển thị cho nhân viên và phải chốt lại sau khi sửa. Số hợp đồng vẫn bị khóa.";
  const [lastDay, setLastDay] = useState("");
  const wrongDate = !!termination && lastDay !== termination.businessDate;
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
      setLastDay("");
      confirm(false);
      setOpen(false);
    }
  }

  async function submit() {
    if (!confirmed || wrongDate || busy.current || error || (!finalize && !reason.trim())) return;
    busy.current = true;
    setPending(true);
    try {
      if (finalize) await finalizeContract(item.id, version);
      else if (command === "activate") await activateContract(item.id, version, reason);
      else if (command === "expire") await expireContract(item.id, version, reason);
      else if (command === "terminate") await terminateContract(item.id, version, lastDay, reason);
      else await decideContract(item.id, command, version, reason);
      if (mounted.current) reload({ contractMessage: expire ? "Đã xác nhận hết hạn tự nhiên." : activate ? "Đã kích hoạt hợp đồng." : finalize ? "Đã chốt hợp đồng."
        : termination ? "Đã chấm dứt hợp đồng."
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
    {open && <Modal containerClassName={termination || expire ? "contract-draft contract-terminate" : "contract-draft"} title={expire ? label : "Xác nhận " + label.toLowerCase()}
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
        {termination && !error && <>
          {termination.businessDate === item.endDate &&
            <Alert type="warning">Hôm nay là ngày hết hạn. Chỉ chấm dứt nếu có căn cứ riêng ngoài việc hết hạn.</Alert>}
          {termination.approvedLastDay &&
            <Alert type="warning">Hôm nay là ngày làm việc cuối đã duyệt. Thao tác này không hoàn tất đơn nghỉ việc.</Alert>}
          {termination.gapDays > 0 &&
            <Alert type="warning">Sẽ có khoảng trống {termination.gapDays} ngày. Ngày bắt đầu hợp đồng kế tiếp vẫn giữ nguyên.</Alert>}
          <label>Ngày chấm dứt thực tế *
            <input type="date" name="terminationDate" required min={termination.businessDate} max={termination.businessDate}
              disabled={pending} value={lastDay} onChange={e => { setLastDay(e.target.value); confirm(false); }} />
            <small>Ngày cuối hiệu lực là {formatDate(termination.businessDate)}. Kiểm tra nguồn lương sau ngày này.</small>
          </label>
        </>}
        {gap > 0 && <Alert type="warning">Có khoảng trống {gap} ngày giữa hai hợp đồng.</Alert>}
        {activate && item.activation && <Alert type="warning">
          Ngày thực hiện {formatDate(item.activation.businessDate)}. Ngày bắt đầu hiệu lực vẫn là {formatDate(item.activation.effectiveFrom)}.
          {item.activation.overdueDays > 0 && <> Kích hoạt muộn {item.activation.overdueDays} ngày; hệ thống đã kiểm tra điều kiện nhân sự liên tục.</>}
        </Alert>}
        {expire && item.expiration && <Alert type="warning">
          Ngày thực hiện {formatDate(item.expiration.businessDate)}. Hợp đồng đã kết thúc trọn ngày {formatDate(item.endDate)};
          hết hạn từ {formatDate(item.expiration.effectiveFrom)}.
          {item.expiration.overdueDays > 0 && <> Xác nhận muộn {item.expiration.overdueDays} ngày.</>}
          {" "}Không tự thay đổi nhân viên, tài khoản, hợp đồng kế tiếp hoặc hoàn tất đơn nghỉ việc.
        </Alert>}
        {!finalize && !error && <label>{expire ? "Lý do và căn cứ hết hạn tự nhiên" : termination ? "Lý do và căn cứ chấm dứt" : "Lý do"} *
          <textarea name="reason" required maxLength={2000} rows={termination ? 2 : 3} disabled={pending} value={reason}
            onChange={e => { setReason(e.target.value); confirm(false); }} />
        </label>}
        {error ? <Alert>{error}</Alert> : <label className="finalize-check">
          <input type="checkbox" checked={confirmed} disabled={pending} onChange={e => confirm(e.target.checked)} />
          {expire ? "Tôi xác nhận hợp đồng kết thúc tự nhiên đúng ngày thỏa thuận, không có căn cứ chấm dứt độc lập khác."
            : termination ? "Tôi xác nhận căn cứ chấm dứt độc lập và ngày cuối có hiệu lực đã nhập."
            : <>Tôi đã kiểm tra nội dung và xác nhận {label.toLowerCase()}.</>}
        </label>}
        <div className="modal-footer">
          <button className="button button-secondary" disabled={pending} onClick={close}>{error ? "Tải lại hợp đồng" : "Quay lại"}</button>
          {!error && <button className="button button-primary" disabled={!confirmed || wrongDate || pending || (!finalize && !reason.trim())} onClick={submit}>
            {pending ? "Đang xử lý…" : expire ? "Xác nhận hết hạn" : activate ? "Xác nhận kích hoạt" : termination ? "Xác nhận chấm dứt" : finalize ? "Xác nhận chốt"
              : cancel ? "Xác nhận hủy" : "Xác nhận trả về nháp"}</button>}
        </div>
      </div>
    </Modal>}
  </>;
}
