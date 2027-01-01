import { useEffect, useRef, useState, type FormEvent } from "react";
import { useNavigate } from "react-router-dom";
import { ApiRequestError, errorMessage } from "../api/client";
import { draftEmployees, saveDraft, type Contract } from "../api/contracts";
import { Alert, Modal, Pagination } from "../components/Common";
import { types, useContracts } from "./contractView";
import { formatDate } from "../utils/format";

function EmployeePicker({ period, select }: { period: string; select: (id?: number) => void }) {
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(0);
  const query = new URLSearchParams(period);
  query.set("search", search.trim());
  query.set("page", String(page));
  const { data, state } = useContracts(draftEmployees, query.toString());
  function change(next: number) {
    select(undefined);
    setPage(next);
  }
  return <div className="draft-picker">
    <label>Tìm nhân viên
      <input type="search" placeholder="Họ tên hoặc mã nhân viên" maxLength={120} value={search}
        onKeyDown={event => { if (event.key === "Enter") event.preventDefault(); }}
        onChange={event => {
          if (search.trim() !== event.target.value.trim()) change(0);
          setSearch(event.target.value);
        }} />
    </label>
    {state ?? (data && <>
      <label>Nhân viên *
        <select name="employeeId" key={query.toString()} required defaultValue="" disabled={!data.items.length}
          onChange={event => select(Number(event.target.value))}>
          <option value="" disabled>{data.items.length ? "Chọn nhân viên" : "Không có nhân viên phù hợp"}</option>
          {data.items.map(p => <option key={p.id} value={p.id}>{p.name} · {p.code}</option>)}
        </select>
      </label>
      {(page > 0 || data.total > data.size) && <Pagination label="Trang nhân viên"
        onPrevious={page ? () => change(page - 1) : undefined}
        onNext={(page + 1) * data.size < data.total ? () => change(page + 1) : undefined}>
        Trang {page + 1} · {data.total} nhân viên
      </Pagination>}
    </>)}
  </div>;
}

export default function ContractDraftModal({ item, close }: { item?: Contract; close: () => void }) {
  const navigate = useNavigate();
  const source = item?.renewal;
  const renewing = source?.sourceVersion != null;
  const [type, setType] = useState<Contract["type"]>(item?.type ?? "FIXED_TERM");
  const [start, setStart] = useState(renewing ? source.suggestedStart : item?.startDate ?? "");
  const [end, setEnd] = useState(renewing ? "" : item?.endDate ?? "");
  const [employeeId, select] = useState<number>();
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");
  const [blocked, block] = useState(false);
  const busy = useRef(false);
  const mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);
  const fixed = type !== "INDEFINITE_TERM";
  const gap = source && start ? (Date.parse(start) - Date.parse(source.suggestedStart)) / 86400000 : 0;
  const ready = start && gap >= 0 && (!fixed || end >= start);
  const period = new URLSearchParams({ startDate: start });
  if (fixed) period.set("endDate", end);
  const reload = () => navigate(item ? "/contracts/" + item.id : "/contracts", { replace: true });

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy.current || blocked || !ready) return;
    const form = new FormData(event.currentTarget);
    const code = String(form.get("code")).trim();
    if (!code || [...code].length > 50) return setError("Nhập số hợp đồng từ 1 đến 50 ký tự.");
    const target = item && source?.sourceVersion != null ? { id: item.id, sourceVersion: source.sourceVersion }
      : item && item.draftVersion != null ? { id: item.id, version: item.draftVersion }
      : !item && employeeId ? { employeeId } : null;
    if (!target) return setError("Chọn một nhân viên đủ điều kiện.");
    busy.current = true;
    setPending(true);
    setError("");
    try {
      const saved = await saveDraft({ code, type, startDate: start, endDate: fixed ? end : null,
        signedDate: String(form.get("signedDate")) || null }, target);
      if (mounted.current) navigate("/contracts/" + saved.id, { replace: !!item, state: { draftSaved: true } });
    } catch (reason) {
      if (!mounted.current) return;
      const status = reason instanceof ApiRequestError ? reason.status : 0;
      const uncertain = !status || status >= 500 || status === 408;
      block(uncertain || [401, 403, 404, 409].includes(status));
      setError(uncertain ? "Chưa xác định được kết quả lưu. Hãy kiểm tra hợp đồng trước khi thao tác lại."
        : errorMessage(reason));
      setPending(false);
      busy.current = false;
    }
  }

  return <Modal title={renewing ? "Gia hạn hợp đồng" : item ? "Sửa bản nháp" : "Tạo bản nháp"} containerClassName="contract-draft"
    description={source ? "Bản nháp gia hạn chưa có hiệu lực. Hợp đồng nguồn được giữ nguyên."
      : "Bản nháp có thể trùng thời gian với hợp đồng khác và chưa có hiệu lực."}
    onClose={() => { if (!busy.current) (blocked ? reload : close)(); }}>
    <form className="modal-form" onSubmit={submit} aria-busy={pending}>
      {source && <div className="renewal-source">
        <strong>Hợp đồng nguồn {source.sourceCode}</strong>
        <span>Kết thúc hiệu lực ngày {formatDate(source.effectiveEnd)}.</span>
        <span>Ngày bắt đầu đề xuất {formatDate(source.suggestedStart)}.</span>
      </div>}
      <fieldset className="form-grid" disabled={pending || blocked}>
        <label className={item ? undefined : "field-full"}>Số hợp đồng *
          <input name="code" required readOnly={item?.actions?.codeLocked} defaultValue={renewing ? "" : item?.code}
            placeholder="Nhập số hợp đồng duy nhất" />
          {item?.actions?.codeLocked && <small>Số hợp đồng đã khóa từ lần chốt đầu tiên.</small>}</label>
        {item && <label>Nhân viên<input disabled value={item.employeeName ? item.employeeName + " · " + item.employeeCode : "—"} /></label>}
        <label>Loại hợp đồng *<select name="type" value={type} onChange={event => {
          setType(event.target.value as Contract["type"]);
          select(undefined);
          if (event.target.value === "INDEFINITE_TERM") setEnd("");
        }}>{Object.entries(types).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select></label>
        <label>Trạng thái<input disabled value="Bản nháp" /></label>
        <label>Ngày bắt đầu *<input type="date" name="startDate" required min={source?.suggestedStart} value={start}
          onChange={e => { setStart(e.target.value); select(undefined); }} /></label>
        <label>Ngày kết thúc{fixed && " *"}<input type="date" name="endDate" min={start} disabled={!fixed} required={fixed}
          value={end} onChange={e => { setEnd(e.target.value); select(undefined); }} />
          {!fixed && <small>Hợp đồng không xác định thời hạn.</small>}</label>
        <label className="field-full">Ngày ký<input type="date" name="signedDate" defaultValue={renewing ? "" : item?.signedDate ?? ""} />
          <small>Không bắt buộc khi lưu nháp.</small></label>
        {fixed && start && end && end < start && <span className="field-error field-full" role="alert">
          Ngày kết thúc phải từ ngày bắt đầu trở đi.
        </span>}
        {!item && (ready ? <EmployeePicker key={type + period.toString()} period={period.toString()} select={select} />
          : <small>Nhập thời hạn hợp lệ để chọn nhân viên.</small>)}
      </fieldset>
      {gap < 0 && <Alert>Ngày bắt đầu phải sau ngày kết thúc hiệu lực của hợp đồng nguồn.</Alert>}
      {gap > 0 && <Alert type="warning">Có khoảng trống {gap} ngày giữa hai hợp đồng.</Alert>}
      {error && <Alert>{error}</Alert>}
      <div className="modal-footer">
        {blocked ? <button className="button button-primary" type="button" onClick={reload}>
          {item ? "Tải lại hợp đồng" : "Tải lại danh sách"}</button> : <>
          <button className="button button-secondary" type="button" disabled={pending} onClick={close}>Đóng</button>
          <button className="button button-primary" type="submit" disabled={pending || gap < 0 || (!item && !employeeId)}>
            {pending ? "Đang lưu…" : renewing ? "Tạo bản nháp gia hạn" : "Lưu bản nháp"}</button>
        </>}
      </div>
    </form>
  </Modal>;
}
