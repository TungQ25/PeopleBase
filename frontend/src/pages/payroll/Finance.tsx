import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { post, useData } from "../my-attendance/data";
import { signed, money, type Context } from "./model";
type Delivery = {
  packet: {
    id: number;
    reconciliationId: number;
    revision: number;
    originPeriodId: number;
    originRunId: number;
    employeeId: number;
    targetPeriodId: number;
    remainingNetDelta: number;
    requiredReviews: string[];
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
    adjustments: {
      id: number;
      status: string;
      signedAmount: number;
      postedRunId: number | null;
    }[];
  };
};
export function Finance({ ctx, run }: { ctx: Context; run: number }) {
  const { can } = useAuth();
  const [open, set] = useState(false),
    [lookup, find] = useState({ id: 0, revision: 0 }),
    [created, save] = useState<Delivery | null>(null);
  const path = ctx.path + "/finance-handover";
  const { data, state } = useData<Delivery>(
    lookup.id ? path + "/" + lookup.id : null,
    lookup.revision,
  );
  const delivery = created ?? data;
  return (
    <details className="pr-box">
      <summary>Bàn giao Finance</summary>
      <p>
        Gói bàn giao dùng để Finance kiểm tra, chưa ghi điều chỉnh hoặc chi trả.
      </p>
      {can("payroll.handover_finance", nonSelfScopes) && (
        <button className="button button-secondary" onClick={() => set(true)}>
          Tạo gói bàn giao
        </button>
      )}
      {open && (
        <Command
          title="Bàn giao Finance"
          close={() => set(false)}
          done={() => find({ id: 0, revision: 0 })}
          submit={async (f, requestKey, reason) => {
            const res = await post<Delivery>(path, {
              requestKey,
              reason,
              reconciliationId: Number(f.get("reconciliation")),
            });
            save(res);
            return "Đã lập gói";
          }}
        >
          <label>
            ID đối soát đã lập cho kỳ này
            <input required type="number" min="1" name="reconciliation" />
          </label>
        </Command>
      )}
      <form
        className="ws-tools"
        onSubmit={(e) => {
          e.preventDefault();
          save(null);
          find({
            id: Number(new FormData(e.currentTarget).get("packet")),
            revision: lookup.revision + 1,
          });
        }}
      >
        <label>
          ID gói bàn giao
          <input name="packet" required type="number" min="1" />
        </label>
        <button className="text-button">Tra cứu trạng thái</button>
      </form>
      {state}
      {delivery &&
        (delivery.packet.originPeriodId === ctx.period.id &&
        delivery.packet.originRunId === run &&
        (!lookup.id || lookup.id === delivery.packet.id) ? (
          <Status {...delivery} />
        ) : (
          <p>Gói không khớp kỳ hoặc lần tính đã duyệt.</p>
        ))}
    </details>
  );
}
function Status({ packet: p, finance: f }: Delivery) {
  return (
    <div className="pr-box">
      <strong>
        Gói #{p.id} · Đối soát #{p.reconciliationId} v{p.revision} · NV #
        {p.employeeId} → kỳ #{p.targetPeriodId}
      </strong>
      <p>
        {f.received ? "Finance đã tiếp nhận" : "Chờ Finance tiếp nhận"} ·{" "}
        {f.status}
      </p>
      <p>
        Chênh lệch còn lại {signed(p.remainingNetDelta)} · Dư lương gốc{" "}
        {money(f.outstanding)} · {f.settlementStatus}
      </p>
      {p.items.map((i) => (
        <p key={i.number}>
          {i.component} · Lũy kế {signed(i.cumulativeDelta)} · Đã ghi nhận{" "}
          {signed(i.recognizedDelta)} · Còn lại {signed(i.remainingDelta)}
        </p>
      ))}
      {p.requiredReviews.map((x) => (
        <p key={x}>Cần kiểm tra · {x}</p>
      ))}
      {f.adjustments.map((a) => (
        <p key={a.id}>
          Điều chỉnh #{a.id} · {signed(a.signedAmount)} · {a.status} · Lần ghi{" "}
          {a.postedRunId ?? "—"}
        </p>
      ))}
    </div>
  );
}
