import { useState } from "react";
import { ApiRequestError } from "../../api/client";
import { Alert, EmptyState, Modal, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { post, useData } from "../my-attendance/data";
import { Download } from "./Download";
import { labels } from "./model";
import {
  matchesPublicationReceipt, publicationActions, publicationLabel, publicationOperation, readinessLabels,
  type DocumentEvent, type ManagementDetail, type PublicationAction, type PublicationReceipt,
} from "./payslipManagement";

const actionLabels: Record<PublicationAction, string> = {
  PUBLISH: "Phát hành", REPLACE: "Thay thế", WITHDRAW: "Thu hồi", REPUBLISH: "Phát hành lại",
};
const effects: Record<PublicationAction, string> = {
  PUBLISH: "Phiếu sẽ hiển thị cho nhân viên có quyền xem phiếu cá nhân.",
  REPLACE: "Tài liệu mới sẽ thay bản đang phát hành. Lịch sử và kết quả lương đã duyệt được giữ lại.",
  WITHDRAW: "Nhân viên sẽ mất quyền xem và tải phiếu trên hệ thống. Các bản đã tải xuống vẫn tồn tại.",
  REPUBLISH: "Phiếu đã thu hồi sẽ có bản phát hành mới. Lịch sử thu hồi được giữ lại.",
};
const pageSize = 20;

export function Publication({ data, path, params, showHistory, toggleHistory, refresh }: {
  data: ManagementDetail; path: string; params: string; showHistory: boolean;
  toggleHistory: () => void; refresh: (notice?: string) => void;
}) {
  const { payslip: { version }, latestDocument, publicationReadiness } = data;
  const [checking, check] = useState(false);
  const [action, choose] = useState<PublicationAction>();
  const [needsRefresh, markStale] = useState(false);
  const actions = publicationActions(data);
  const expectedRevision = latestDocument?.revision ?? 0;
  const approvedSelection = version.complete && version.selected && version.runStatus === "APPROVED";

  const facts = (
    <dl className="pr-period-facts pr-source-cards">
      <div><dt>Phiếu lương</dt><dd>#{version.payslipId} · Nhân viên #{version.employeeId}</dd></div>
      <div><dt>Phiên tính và bản chụp</dt><dd>#{version.runId} · Phiên {version.runVersion}
        <small>Bản chụp phiên {version.snapshotVersion} · {version.runStatus === "SUPERSEDED"
          ? "Đã thay thế" : labels[version.runStatus] ?? version.runStatus}</small></dd></div>
      <div><dt>Phiên được chọn của kỳ</dt><dd>{version.selected ? "Được chọn" : "Phiên ngoài lựa chọn"}</dd></div>
      <div><dt>Tài liệu hiện hành</dt><dd>{publicationLabel({ version, latestDocument })}
        {latestDocument && <small>Tài liệu v{latestDocument.revision}</small>}</dd></div>
    </dl>
  );
  return (
    <div className="pr-periods">
      <div className="ws-tools">
        <button type="button" className="button button-secondary" onClick={() => check(true)}>
          Kiểm tra điều kiện phát hành
        </button>
        {approvedSelection && <button type="button" className="button button-secondary"
          aria-expanded={showHistory} onClick={toggleHistory}>Lịch sử phát hành</button>}
      </div>
      {approvedSelection && showHistory && <History path={path} params={params} payslipId={version.payslipId} />}
      {checking && !action && (
        <Modal title="Điều kiện phát hành phiếu lương" containerClassName="pr-period-dialog" onClose={() => check(false)}>
          <div className="am-detail">
            {facts}
            <Alert type={publicationReadiness === "READY" ? "success" : "info"}>
              {readinessLabels[publicationReadiness] ?? "Chưa xác minh điều kiện phát hành"}
            </Alert>
            <p className="pr-note">Phát hành phiếu và chi trả lương được xử lý riêng.</p>
            <div className="ws-tools">
              <button type="button" className="button button-secondary" onClick={() => check(false)}>Quay lại phiếu</button>
              {actions.map((item) => (
                <button key={item} type="button" className={item === "WITHDRAW" ? "button button-secondary" : "button button-primary"}
                  onClick={() => choose(item)}>{actionLabels[item]}</button>
              ))}
            </div>
          </div>
        </Modal>
      )}
      {action && (
        <Command title={actionLabels[action] + " phiếu lương"} containerClassName="pr-period-dialog"
          cancelLabel="Quay lại điều kiện" submitLabel={"Xác nhận " + actionLabels[action].toLocaleLowerCase("vi")}
          submitDisabled={needsRefresh || !actions.includes(action)}
          close={() => choose(undefined)} done={(notice) => { check(false); refresh(notice); }}
          afterReason={needsRefresh && <button type="button" className="text-button" onClick={() => refresh()}>
            Tải lại phiếu và kiểm tra phiên
          </button>}
          submit={async (_, requestKey, reason) => {
            let receipt: PublicationReceipt;
            try {
              receipt = await post<PublicationReceipt>(path + "/publication", {
                requestKey, reason, operation: publicationOperation(action), expectedRevision,
              });
            } catch (error) {
              if (error instanceof ApiRequestError && [403, 404, 409].includes(error.status)) markStale(true);
              throw error;
            }
            if (!matchesPublicationReceipt(receipt, version, action, expectedRevision)) {
              markStale(true);
              throw new Error("Chưa xác nhận được kết quả cho phiên này. Tải lại phiếu trước khi thao tác tiếp.");
            }
            return actionLabels[action] + " thành công · Tài liệu v" + receipt.document.revision;
          }}>
          {facts}
          <p>{effects[action]}</p>
        </Command>
      )}
    </div>
  );
}

function History({ path, params, payslipId }: { path: string; params: string; payslipId: number }) {
  const { can } = useAuth();
  const [pages, setPages] = useState<number[]>([]);
  const cursor = pages.at(-1);
  const docs = path + "/documents";
  const { data, state } = useData<DocumentEvent[]>(docs + params + "&limit=" + (pageSize + 1)
    + (cursor === undefined ? "" : "&beforeRevision=" + cursor));
  const valid = data?.every((event, i) => event.payslipId === payslipId && event.revision > 0
    && (i === 0 ? cursor === undefined || event.revision < cursor : event.revision < data[i - 1].revision));
  const rows = valid ? data?.slice(0, pageSize) : undefined;
  const more = valid && (data?.length ?? 0) > pageSize;
  return (
    <section className="pr-periods" aria-label="Lịch sử phiên bản tài liệu">
      <h4>Lịch sử phiên bản tài liệu</h4>
      {state}
      {data && !valid && <Alert>Lịch sử trả về khác phiếu hoặc sai thứ tự phiên bản.</Alert>}
      {rows && (rows.length ? (
        <div className="pr-period-table"><TableScroll label="Các phiên bản tài liệu phiếu lương">
          <table>
            <thead><tr><th scope="col">Tài liệu</th><th scope="col">Thao tác</th><th scope="col">Thời điểm</th>
              <th scope="col">Người xử lý</th><th scope="col">Tải tài liệu</th></tr></thead>
            <tbody>{rows.map((event) => (
              <tr key={event.revision}>
                <th scope="row">v{event.revision}{event.templateVersion && <small>Mẫu {event.templateVersion}</small>}</th>
                <td>{event.operation === "PUBLISH" && event.revision > 1
                  ? actionLabels.REPUBLISH : actionLabels[event.operation as PublicationAction] ?? "Chưa xác định"}</td>
                <td>{timestamp(event.recordedAt)}</td>
                <td>{event.actorId == null ? "—" : "#" + event.actorId}</td>
                <td>{(event.operation === "PUBLISH" || event.operation === "REPLACE") && can("payroll.export", nonSelfScopes)
                  ? <Download path={docs + "/" + event.revision + params} /> : "—"}</td>
              </tr>
            ))}</tbody>
          </table>
        </TableScroll></div>
      ) : <EmptyState title="Chưa có phiên bản tài liệu"
        description="Các lần phát hành, thay thế và thu hồi của phiếu sẽ xuất hiện tại đây." />)}
      {(pages.length > 0 || more) && (
        <div className="ws-tools">
          <button type="button" className="text-button" disabled={!pages.length}
            onClick={() => setPages(pages.slice(0, -1))}>Mới hơn</button>
          <span aria-live="polite">Trang {pages.length + 1}</span>
          <button type="button" className="text-button" disabled={!more}
            onClick={() => { const last = rows?.at(-1); if (last) setPages([...pages, last.revision]); }}>Cũ hơn</button>
        </div>
      )}
    </section>
  );
}
