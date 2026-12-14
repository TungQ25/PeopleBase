import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { Alert } from "../../components/Common";
import { post, useData } from "../my-attendance/data";
import type { Version } from "./Slip";
import { Download } from "./Download";
const labels = {
  PUBLISH: "Phát hành",
  REPLACE: "Thay thế",
  WITHDRAW: "Thu hồi",
};
type Operation = keyof typeof labels;
type Doc = {
  revision: number;
  operation: Operation;
  recordedAt: string;
  actorId: number | null;
  templateVersion: string;
};
export function Publication({
  path,
  purpose,
  v,
}: {
  path: string;
  purpose: string;
  v: Version;
}) {
  const { can } = useAuth();
  const [op, set] = useState<Operation | null>(null),
    [notice, show] = useState(""),
    [pages, page] = useState<number[]>([]),
    [rev, reload] = useState(0);
  const docs = path + "/documents";
  const { data, state } = useData<Doc[]>(
    docs + purpose + (pages.length ? "&beforeRevision=" + pages.at(-1) : ""),
    rev,
  );
  const latest = data?.[0];
  const active = latest && latest.operation !== "WITHDRAW";
  function action(k: Operation) {
    return (
      <button className="button button-secondary" onClick={() => set(k)}>
        {labels[k]}
      </button>
    );
  }
  return (
    <div className="pr-box">
      <h3>Lịch sử phát hành · Phiếu #{v.payslipId}</h3>
      {notice && <Alert type="success">{notice}</Alert>}
      {state}
      {data && (
        <>
          {!pages.length && (
            <>
              <strong>
                {active
                  ? "Đang phát hành · v" + latest.revision
                  : latest
                    ? "Đã thu hồi"
                    : "Chưa phát hành"}
              </strong>
              {can("payroll.publish", nonSelfScopes) && (
                <div className="ws-tools">
                  {active ? (
                    <>
                      {action("REPLACE")}
                      {action("WITHDRAW")}
                    </>
                  ) : (
                    action("PUBLISH")
                  )}
                </div>
              )}
            </>
          )}
          {data.map((x) => (
            <div key={x.revision}>
              <p>
                v{x.revision} · {labels[x.operation]} ·{" "}
                {timestamp(x.recordedAt)} · Người xử lý #{x.actorId ?? "—"}
              </p>
              {x.operation !== "WITHDRAW" &&
                can("payroll.export", nonSelfScopes) && (
                  <Download path={docs + "/" + x.revision + purpose} />
                )}
            </div>
          ))}
          {!data.length && !!pages.length && <p>Đã hết lịch sử.</p>}
          {!!pages.length && (
            <button
              className="text-button"
              onClick={() => page(pages.slice(0, -1))}
            >
              Mới hơn
            </button>
          )}
          {data.length === 20 && (
            <button
              className="text-button"
              onClick={() => page([...pages, data[data.length - 1].revision])}
            >
              Cũ hơn
            </button>
          )}
          {op && (
            <Command
              title={labels[op] + " phiếu #" + v.payslipId}
              close={() => set(null)}
              done={(text) => {
                show(text);
                reload(rev + 1);
              }}
              submit={async (_, requestKey, reason) => {
                const r = await post<{ document: Doc }>(path + "/publication", {
                  requestKey,
                  reason,
                  operation: op,
                  expectedRevision: latest?.revision ?? 0,
                });
                return labels[op] + " thành công · v" + r.document.revision;
              }}
            >
              <p>
                {v.periodCode} · Nhân viên #{v.employeeId} · Lần tính v
                {v.runVersion}
              </p>
              <p>
                {op === "WITHDRAW"
                  ? "Nhân viên sẽ mất quyền xem và tải phiếu này trên hệ thống. Không thể xóa bản đã tải xuống."
                  : op === "REPLACE"
                    ? "Bản mới thay bản đang phát hành. Giữ nguyên bảng lương đã duyệt và lịch sử."
                    : "Nhân viên được xem và tải phiếu đã phát hành. Không ghi thanh toán."}
              </p>
            </Command>
          )}
        </>
      )}
    </div>
  );
}
