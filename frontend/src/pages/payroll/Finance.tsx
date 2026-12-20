import { useState } from "react";
import { ApiRequestError } from "../../api/client";
import { Alert, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { post, useData } from "../my-attendance/data";
import { signed, money, type Context } from "./model";
import type { Run } from "./runModel";

type Origin = {
  reconciliationId: number;
  revision: number;
  originPeriodId: number;
  originRunId: number;
  originSnapshotId: number;
  employeeId: number;
  targetPeriodId: number;
  sourceFingerprint: string;
  requiredReviews: string[];
};
type Candidate = Origin & { signedNetDelta: number; existingPacketId: number | null };
type Delivery = {
  packet: Origin & {
    id: number;
    payslipId: number;
    remainingNetDelta: number;
    items: {
      number: number;
      component: string;
      cumulativeDelta: number;
      recognizedDelta: number;
      remainingDelta: number;
    }[];
  };
  finance: {
    received: boolean;
    status: string;
    outstanding: number | null;
    settlementStatus: string;
    adjustments: { id: number; status: string; signedAmount: number; postedRunId: number | null }[];
  };
};

const reviews: Record<string, string> = {
  FINANCE_APPROVAL_AND_POSTING_REQUIRED: "Tài chính cần duyệt và ghi nhận",
  TAX_INSURANCE_REVIEW_REQUIRED: "Cần đối chiếu thuế và bảo hiểm",
  NEGATIVE_NET: "Rà soát thực nhận âm",
  ZERO_NET_REVIEW_REQUIRED: "Rà soát thực nhận bằng 0",
};
const states: Record<string, string> = {
  PENDING_FINANCE: "Chờ Tài chính tiếp nhận",
  RECEIVED_ZERO_DELTA: "Tài chính đã tiếp nhận gói có chênh lệch bằng 0",
  POSTED_BY_FINANCE: "Tài chính đã ghi nhận điều chỉnh",
  FINANCE_IN_PROGRESS: "Tài chính đang xử lý",
};

const initialLookup = { id: 0, revision: 0 };

function isOrigin(period: number, run: Run, value: Origin) {
  return value.originPeriodId === period && value.originRunId === run.id && value.originSnapshotId === run.snapshotId;
}

export function Finance({ ctx, run }: { ctx: Context; run: Run }) {
  const { can } = useAuth();
  const allowed = can("payroll.handover_finance", nonSelfScopes);
  const [open, set] = useState(false);
  const [lookup, find] = useState(initialLookup);
  const [reconciliation, inspect] = useState(initialLookup);
  const [created, save] = useState<Delivery | null>(null);
  const [stale, invalidate] = useState(false);
  const path = ctx.path + "/finance-handover";
  const { data, state } = useData<Delivery>(lookup.id ? path + "/" + lookup.id : null, lookup.revision);
  const candidate = useData<Candidate>(allowed && reconciliation.id
    ? path + "/candidates/" + reconciliation.id : null, reconciliation.revision);
  const prepared = candidate.data && candidate.data.reconciliationId === reconciliation.id
    && isOrigin(ctx.period.id, run, candidate.data) ? candidate.data : undefined;
  const delivery = created ?? data;
  const matchingDelivery = delivery && isOrigin(ctx.period.id, run, delivery.packet)
    && (!lookup.id || lookup.id === delivery.packet.id);
  return (
    <section className="pr-periods" aria-label="Bàn giao tài chính">
      <h3>Bàn giao tài chính</h3>
      <p>Phiên đã duyệt {run.version} · Lần tính #{run.id} · Bản chụp #{run.snapshotId}, phiên {run.snapshotVersion}.
        Gói bàn giao chuyển kết quả đối soát sang Tài chính để xử lý theo quy trình riêng.</p>
      {allowed && (
        <form className="ws-tools" onSubmit={(e) => {
          e.preventDefault();
          const id = Number(new FormData(e.currentTarget).get("reconciliation"));
          if (!Number.isSafeInteger(id) || id < 1) return;
          set(false);
          invalidate(false);
          save(null);
          find(initialLookup);
          inspect((value) => ({ id, revision: value.revision + 1 }));
        }}>
          <label>ID đối soát nguồn<input required type="number" min="1" max={Number.MAX_SAFE_INTEGER} step="1" name="reconciliation" /></label>
          <button className="button button-secondary">Kiểm tra đối soát</button>
        </form>
      )}
      {candidate.state}
      {candidate.data && !prepared && <Alert>Đối soát khác kỳ, lần tính hoặc bản chụp đã duyệt đang xem.</Alert>}
      {prepared && (
        <section className="pr-box" aria-label="Đối soát để bàn giao">
          <HandoverFacts origin={prepared} />
          <p>Chênh lệch lũy kế đã đối soát <strong>{signed(prepared.signedNetDelta)}</strong></p>
          <ReviewList required={prepared.requiredReviews} />
          <div className="ws-tools">
            {prepared.existingPacketId != null
              ? <button type="button" className="text-button" onClick={() => {
                const id = prepared.existingPacketId;
                if (id != null) { save(null); find((value) => ({ id, revision: value.revision + 1 })); }
              }}>Xem gói #{prepared.existingPacketId}</button>
              : <button type="button" className="button button-primary" disabled={stale} onClick={() => set(true)}>Tạo gói bàn giao</button>}
          </div>
          {stale && <Alert type="warning">Kiểm tra lại đối soát trước khi lập gói.</Alert>}
        </section>
      )}
      {open && prepared && (
        <Command title="Bàn giao tài chính" containerClassName="pr-period-dialog" cancelLabel="Quay lại"
          close={() => set(false)} submitLabel="Lập gói bàn giao" submitDisabled={stale}
          done={() => { find(initialLookup); inspect(initialLookup); }}
          submit={async (_, requestKey, reason) => {
            try {
              const result = await post<Delivery>(path, { requestKey, reason, reconciliationId: prepared.reconciliationId });
              if (!isOrigin(ctx.period.id, run, result.packet) || result.packet.reconciliationId !== prepared.reconciliationId
                || result.packet.revision !== prepared.revision || result.packet.sourceFingerprint !== prepared.sourceFingerprint) {
                invalidate(true);
                throw Error("Gói trả về khác phiên đối soát. Tra cứu lại để xác minh.");
              }
              save(result);
              return "Đã lập gói #" + result.packet.id;
            } catch (error) {
              if (error instanceof ApiRequestError && error.status === 409) invalidate(true);
              throw error;
            }
          }}>
          <HandoverFacts origin={prepared} />
          <p className="pr-note">Gói sẽ ở trạng thái chờ Tài chính tiếp nhận. Phê duyệt điều chỉnh và chi trả thực hiện tại phân hệ phụ trách.</p>
        </Command>
      )}
      <form className="ws-tools" onSubmit={(e) => {
        e.preventDefault();
        const id = Number(new FormData(e.currentTarget).get("packet"));
        if (!Number.isSafeInteger(id) || id < 1) return;
        save(null);
        find((value) => ({ id, revision: value.revision + 1 }));
      }}>
        <label>ID gói bàn giao<input name="packet" required type="number" min="1" max={Number.MAX_SAFE_INTEGER} step="1" /></label>
        <button className="text-button">Tra cứu gói bàn giao</button>
      </form>
      {state}
      {delivery && (matchingDelivery ? <Status {...delivery} /> : <Alert>Gói khác kỳ, lần tính hoặc bản chụp đã duyệt đang xem.</Alert>)}
    </section>
  );
}

function HandoverFacts({ origin }: { origin: Origin }) {
  return (
    <dl className="pr-period-facts pr-source-cards">
      <div><dt>Đối soát</dt><dd>#{origin.reconciliationId} · Phiên {origin.revision}</dd></div>
      <div><dt>Lần tính và bản chụp gốc</dt><dd>#{origin.originRunId} · Bản chụp #{origin.originSnapshotId}</dd></div>
      <div><dt>Kỳ nhận</dt><dd>#{origin.targetPeriodId} · Nhân viên #{origin.employeeId}</dd></div>
      <div><dt>Dấu vân tay nguồn đối soát</dt><dd><code>{origin.sourceFingerprint}</code></dd></div>
    </dl>
  );
}

function ReviewList({ required }: { required: string[] }) {
  return required.length ? (
    <ul className="pr-lock-checks">{required.map((code, index) => <li key={code + index}>{reviews[code] ?? code}</li>)}</ul>
  ) : null;
}

function Status({ packet, finance }: Delivery) {
  return (
    <section className="pr-box" aria-label="Trạng thái gói bàn giao">
      <h4>Gói bàn giao #{packet.id}</h4>
      <HandoverFacts origin={packet} />
      <p><strong>{states[finance.status] ?? finance.status}</strong> · Phiếu gốc #{packet.payslipId}</p>
      <dl className="pr-period-facts pr-source-cards">
        <div><dt>Chênh lệch còn lại</dt><dd>{signed(packet.remainingNetDelta)}</dd></div>
        <div><dt>Dư lương gốc</dt><dd>{money(finance.outstanding)}<small>{finance.settlementStatus}</small></dd></div>
      </dl>
      <div className="pr-period-table"><TableScroll label="Các khoản trong gói bàn giao"><table>
        <thead><tr><th scope="col">Khoản</th><th scope="col">Chênh lệch lũy kế</th>
          <th scope="col">Đã ghi nhận</th><th scope="col">Còn lại</th></tr></thead>
        <tbody>{packet.items.map((item) => <tr key={item.number}>
          <th scope="row">{item.component}</th><td>{signed(item.cumulativeDelta)}</td>
          <td>{signed(item.recognizedDelta)}</td><td>{signed(item.remainingDelta)}</td>
        </tr>)}</tbody>
      </table></TableScroll></div>
      <ReviewList required={packet.requiredReviews} />
      {finance.adjustments.map((a) => <p key={a.id}>
        Điều chỉnh #{a.id} · {signed(a.signedAmount)} · {a.status} · Lần ghi {a.postedRunId ?? "—"}
      </p>)}
    </section>
  );
}
