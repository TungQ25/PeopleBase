import { useState, useRef } from "react";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { useData, post } from "../my-attendance/data";
import { request } from "../../api/client";
import { DateTimeField } from "../../components/DateTimeField";
import { timestamp } from "../../utils/localDateTime";
import { useAuth } from "../../context/AuthContext";
import { organizationScope } from "../../routes/permissions";
import { span, type Period as Range } from "../payroll-policies/period";
import { url, checkMonth, type Context } from "./model";
type Policy = Range & { id: number; planCode: string; versionNo: number };
export function Create({
  close,
  done,
}: {
  close: () => void;
  done: (s: string, n: number) => void;
}) {
  const { data, state } = useData<Policy[]>("/api/payroll/policies");
  const created = useRef(0);
  return (
    <Command
      title="Tạo kỳ lương"
      close={close}
      done={(s) => done(s, created.current)}
      submit={async (f, _, reason) => {
        const month = field(f, "month"),
          payoutTargetDate = field(f, "payout"),
          code = field(f, "code"),
          policyId = Number(field(f, "policy"));
        const policy = data?.find((p) => p.id === policyId);
        if (!policy || !code)
          throw Error("Nhập mã kỳ và chọn chính sách lương.");
        checkMonth(month, payoutTargetDate, policy);
        const r = await post<{ id: number }>(url, {
          month,
          payoutTargetDate,
          policyId,
          code,
          reason,
        });
        created.current = r.id;
        return "Đã tạo kỳ " + code + " #" + r.id;
      }}
    >
      <label>
        Mã kỳ
        <input name="code" required maxLength={50} />
      </label>
      <label>
        Tháng lương
        <DateTimeField name="month" kind="month" required />
      </label>
      {state}
      <label>
        Chính sách lương
        <select required name="policy" defaultValue="">
          <option value="">Chọn chính sách</option>
          {data?.map((p) => (
            <option key={p.id} value={p.id}>
              {p.planCode} · Phiên {p.versionNo} · {span(p)}
            </option>
          ))}
        </select>
      </label>
      <label>
        Ngày trả dự kiến
        <DateTimeField name="payout" required />
      </label>
    </Command>
  );
}
type Metadata = {
  revision: number;
  displayName: string;
  note: string | null;
  changedAt: string;
};
type Info = {
  metadata: Metadata;
  policy: {
    currency: string;
    roundingRule: string;
    workCreditPolicyId: number;
    overtimeBasisPolicyId: number;
  };
};
export function Overview({ ctx }: { ctx: Context }) {
  const { can } = useAuth();
  const [edit, set] = useState(false);
  const { data, state } = useData<Info>(ctx.path);
  const h = useData<{
    events: { action: string; occurredAt: string; reason: string }[];
    revisions: Metadata[];
  }>(ctx.path + "/history");
  return (
    <>
      {state}
      {data && (
        <>
          <p>
            Chính sách #{ctx.period.policyId} · Công #
            {data.policy.workCreditPolicyId} · Căn cứ OT #
            {data.policy.overtimeBasisPolicyId} · {data.policy.currency} ·{" "}
            {data.policy.roundingRule}
          </p>
          <p>{data.metadata.note}</p>
          {ctx.period.status === "OPEN" &&
            can("payroll.manage_period", organizationScope) && (
              <div>
                <button
                  className="button button-secondary"
                  onClick={() => set(true)}
                >
                  Sửa thông tin kỳ
                </button>
              </div>
            )}
          {edit && (
            <Command
              title="Sửa thông tin kỳ"
              close={() => set(false)}
              done={ctx.done}
              submit={async (f, _, reason) => {
                await request(ctx.path + "/metadata", {
                  method: "PUT",
                  body: JSON.stringify({
                    displayName: field(f, "name"),
                    note: field(f, "note"),
                    expectedRevision: data.metadata.revision,
                    reason,
                  }),
                });
                return "Đã cập nhật thông tin kỳ.";
              }}
            >
              <label>
                Tên hiển thị
                <input
                  name="name"
                  defaultValue={data.metadata.displayName ?? ""}
                  required
                  maxLength={150}
                />
              </label>
              <label>
                Ghi chú
                <textarea
                  name="note"
                  maxLength={1000}
                  defaultValue={data.metadata.note ?? ""}
                />
              </label>
            </Command>
          )}
        </>
      )}
      <h3>Lịch sử kỳ</h3>
      {h.state}
      {h.data?.revisions.map((r) => (
        <p key={r.revision}>
          Phiên {r.revision} · {r.displayName} · {r.note}
        </p>
      ))}
      {h.data?.events.map((e, i) => (
        <p key={i}>
          {timestamp(e.occurredAt)} · {e.action} · {e.reason}
        </p>
      ))}
    </>
  );
}
