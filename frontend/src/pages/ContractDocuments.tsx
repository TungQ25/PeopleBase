import { useEffect, useRef, useState } from "react";
import { ApiRequestError, errorMessage } from "../api/client";
import { contractDocument, downloadContractDocument, uploadContractDocument, type ContractDocument } from "../api/contractDocuments";
import type { Contract } from "../api/contracts";
import { Alert } from "../components/Common";
import { useAuth } from "../context/AuthContext";
import { formatNumber } from "../utils/format";

export default function ContractDocuments({ item }: { item: Contract }) {
  const { can } = useAuth();
  const read = can("contract.view", ["ORGANIZATION"]) && can("contract.download_file", ["ORGANIZATION"]);
  const write = can("contract.view", ["ORGANIZATION"]) && can("contract.upload_file", ["ORGANIZATION"])
    && ["DRAFT", "PENDING_EFFECTIVE", "ACTIVE"].includes(item.status);
  return read || write ? <Documents key={`${item.id}/${read}/${write}`} item={item} read={read} write={write} /> : null;
}

function Documents({ item, read, write }: { item: Contract; read: boolean; write: boolean }) {
  const [data, setData] = useState<ContractDocument | null>(null);
  const [loading, setLoading] = useState(read);
  const [generation, reload] = useState(0);
  const [file, setFile] = useState<File | null>(null);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");
  const [uncertain, setUncertain] = useState(false);
  const busy = useRef(false);
  const alive = useRef(true);
  const abort = useRef<AbortController | null>(null);
  const input = useRef<HTMLInputElement | null>(null);
  useEffect(() => {
    alive.current = true;
    return () => { alive.current = false; abort.current?.abort(); };
  }, []);
  useEffect(() => {
    if (!read) return;
    const controller = new AbortController();
    contractDocument(item.id, controller.signal).then(result => {
      if (!controller.signal.aborted) setData(result);
    }).catch(reason => {
      if (!controller.signal.aborted) setError(errorMessage(reason));
    }).finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [item.id, generation, read]);

  function refresh() {
    setData(null); setLoading(read); setError(""); setMessage(""); setFile(null);
    if (input.current) input.current.value = "";
    reload(n => n + 1);
  }
  async function download() {
    if (busy.current) return;
    busy.current = true; setPending(true); setError("");
    const controller = new AbortController(); abort.current = controller;
    try {
      const blob = await downloadContractDocument(item.id, controller.signal);
      if (!alive.current) return;
      const url = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url; link.download = `hop-dong-${item.id}.pdf`; link.click();
      window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch (reason) { if (alive.current && !controller.signal.aborted) setError(errorMessage(reason)); }
    finally { busy.current = false; if (alive.current) setPending(false); }
  }
  async function upload(event: React.FormEvent) {
    event.preventDefault();
    if (!file || busy.current || uncertain) return;
    if (!file.name.toLowerCase().endsWith(".pdf") || file.type !== "application/pdf" || !file.size || file.size > 1024 * 1024) {
      setError("Chọn tệp PDF không rỗng, tối đa 1 MiB."); return;
    }
    busy.current = true; setPending(true); setError(""); setMessage("");
    try {
      await uploadContractDocument(item.id, file, read && data ? data.current?.revision ?? "none" : undefined);
      if (!alive.current) return;
      refresh(); setMessage("Đã lưu tài liệu hợp đồng. Bản cũ được giữ nguyên.");
    } catch (reason) {
      if (!alive.current) return;
      const status = reason instanceof ApiRequestError ? reason.status : 0;
      if (!status || status >= 500 && status !== 503 || status === 408) {
        setUncertain(true);
        setError("Chưa xác định được kết quả. Hãy tải lại trang và kiểm tra trước khi gửi lại tệp.");
      } else if (status === 409) {
        setUncertain(true); setError("Hợp đồng hoặc tài liệu đã thay đổi. Hãy tải lại trang trước khi gửi lại.");
      } else setError(errorMessage(reason));
    } finally { busy.current = false; if (alive.current) setPending(false); }
  }
  return <section className="panel contract-documents" aria-busy={pending || loading}>
    <h2>Tài liệu hợp đồng</h2>
    <p>Tệp không bắt buộc khi chốt hợp đồng. Thay tệp sẽ tạo bản mới; chỉ tải được bản hiện tại.</p>
    {loading && <p role="status">Đang tải thông tin tài liệu…</p>}
    {error && <Alert>{error}</Alert>}
    {message && <Alert type="success">{message}</Alert>}
    {read && data && <>
      {data.current ? <p>PDF · {formatNumber(data.current.byteSize)} byte · {new Date(data.current.uploadedAt).toLocaleString("vi-VN")}</p>
        : <p>Chưa có tài liệu hợp đồng.</p>}
      {!data.ready && <Alert type="warning">Dịch vụ tài liệu chưa sẵn sàng.</Alert>}
    </>}
    {read && <div className="contract-actions">
      {data?.current && <button className="button button-secondary" disabled={pending || !data.ready} onClick={download}>Tải bản hiện tại</button>}
      {!pending && !uncertain && <button className="text-button" onClick={refresh}>Tải lại thông tin tài liệu</button>}
    </div>}
    {write && <form onSubmit={upload} className="modal-form">
      <label htmlFor={`contract-document-file-${item.id}`}>Tệp PDF, tối đa 1 MiB</label>
      <input ref={input} id={`contract-document-file-${item.id}`} name="file" type="file" hidden accept="application/pdf,.pdf"
        disabled={pending || uncertain || read && (!data || !data.ready || !data.canUpload)}
        onChange={event => setFile(event.currentTarget.files?.[0] ?? null)} />
      <div className="contract-actions">
        <button type="button" className="button button-secondary" onClick={() => input.current?.click()}
          disabled={pending || uncertain || read && (!data || !data.ready || !data.canUpload)}>Chọn tệp PDF</button>
        <span className="contract-document-name" role="status">{file?.name ?? "Chưa chọn tệp"}</span>
      </div>
      <button type="submit" className="button button-primary"
        disabled={!file || pending || uncertain || read && (!data || !data.ready || !data.canUpload)}>
        {pending ? "Đang xử lý…" : "Lưu tài liệu"}</button>
    </form>}
  </section>;
}
