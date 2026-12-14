import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { useData, post } from "../my-attendance/data";
import type { Context } from "./model";
type Issue = {
  id: number;
  runId: number | null;
  employeeId: number | null;
  code: string;
  state: string;
  origin: string;
  active: boolean;
  details: string;
  calculationBlocking: boolean;
  approvalBlocking: boolean;
  paymentBlocking: boolean;
};
type Action = { kind: "resolve" | "waive"; issue: Issue } | { kind: "create" };
const titles = {
  create: "Ghi vấn đề",
  resolve: "Xác nhận xử lý",
  waive: "Miễn trừ",
};
export function Issues({ ctx, run }: { ctx: Context; run: number | null }) {
  const [pages, page] = useState<number[]>([]),
    [op, set] = useState<Action | null>(null);
  const path = ctx.path + "/issues";
  const { data, state } = useData<{
    items: Issue[];
    nextBeforeId: number | null;
  }>(path + (pages.length ? "?beforeId=" + pages.at(-1) : ""));
  const { can } = useAuth();
  const edit = !["APPROVED", "CLOSED"].includes(ctx.period.status);
  const resolve = edit && can("payroll.resolve_issue", nonSelfScopes);
  const proof =
    op &&
    (op.kind === "waive" ||
      (op.kind === "resolve" && op.issue.code === "PAYMENT_REVIEW_REQUIRED"));
  return (
    <details className="pr-box">
      <summary>Vấn đề cần rà soát</summary>
      {state}
      {resolve && (
        <button
          className="button button-secondary"
          onClick={() => set({ kind: "create" })}
        >
          Ghi vấn đề
        </button>
      )}
      {data && !data.items.length && <p>Chưa ghi nhận vấn đề.</p>}
      {data?.items.map((i) => (
        <div key={i.id} className="pr-box">
          <strong>
            #{i.id} · {i.code} · {i.state} {i.active ? "· Đang áp dụng" : ""}
          </strong>
          <p>
            {i.runId ? "Lần #" + i.runId : "Toàn kỳ"}{" "}
            {i.employeeId && "· NV #" + i.employeeId}{" "}
            {i.calculationBlocking && "· Chặn tính"}{" "}
            {i.approvalBlocking && "· Chặn duyệt"}{" "}
            {i.paymentBlocking && "· Chặn thanh toán"}
          </p>
          <p>{i.details}</p>
          <Events path={path + "/" + i.id} />
          {edit && i.state === "OPEN" && i.origin !== "LEGACY" && (
            <>
              {resolve &&
                (["REVIEW_NOTE", "PAYMENT_REVIEW_REQUIRED"].includes(i.code) ||
                  (i.code === "ZERO_NET_REVIEW_REQUIRED" &&
                    can("payroll.review", nonSelfScopes))) && (
                  <button
                    className="text-button"
                    onClick={() => set({ kind: "resolve", issue: i })}
                  >
                    Xác nhận xử lý
                  </button>
                )}
              {i.code === "REVIEW_NOTE" &&
                can("payroll.waive_issue", nonSelfScopes) && (
                  <button
                    className="text-button"
                    onClick={() => set({ kind: "waive", issue: i })}
                  >
                    Miễn trừ
                  </button>
                )}
            </>
          )}
        </div>
      ))}
      {!!pages.length && (
        <button
          className="text-button"
          onClick={() => page(pages.slice(0, -1))}
        >
          Mới hơn
        </button>
      )}
      {data?.nextBeforeId && (
        <button
          className="text-button"
          onClick={() => page([...pages, data.nextBeforeId!])}
        >
          Cũ hơn
        </button>
      )}
      {op && (
        <Command
          title={titles[op.kind]}
          done={ctx.done}
          close={() => set(null)}
          submit={async (f, requestKey, reason) => {
            const payload =
              op.kind === "create"
                ? {
                    code: f.get("code"),
                    details: String(f.get("details")).trim(),
                    runId: run,
                    employeeId: Number(f.get("employeeId")) || null,
                    sourceReferenceId: Number(f.get("source")) || null,
                  }
                : { evidenceAssetId: Number(f.get("proof")) || null };
            const i = await post<Issue>(
              op.kind === "create"
                ? path
                : path + "/" + op.issue.id + "/" + op.kind,
              { requestKey, reason, ...payload },
            );
            return "Vấn đề #" + i.id + " · " + i.state;
          }}
        >
          {op.kind === "create" ? (
            <>
              <p>{run ? "Gắn với lần tính #" + run : "Ghi cho kỳ"}</p>
              <label>
                Loại
                <select name="code">
                  <option value="REVIEW_NOTE">Ghi chú rà soát</option>
                  <option value="PAYMENT_REVIEW_REQUIRED">
                    Cần kiểm tra thanh toán
                  </option>
                </select>
              </label>
              <label>
                ID nhân viên (tùy chọn)
                <input name="employeeId" type="number" min="1" />
              </label>
              <label>
                ID nguồn (tùy chọn)
                <input name="source" type="number" min="1" />
              </label>
              <label>
                Nội dung
                <textarea required name="details" maxLength={2000} />
              </label>
            </>
          ) : (
            <p>
              #{op.issue.id} · {op.issue.details}
            </p>
          )}
          {op.kind === "waive" && <p>Cần chính sách miễn trừ có hiệu lực.</p>}
          {proof && (
            <label>
              ID chứng từ quyết định
              <input type="number" min="1" required name="proof" />
            </label>
          )}
        </Command>
      )}
    </details>
  );
}
function Events({ path }: { path: string }) {
  const [open, set] = useState(false);
  const { data, state } = useData<{
    events: {
      id: number;
      actorId: number;
      action: string;
      occurredAt: string;
      reason: string;
    }[];
  }>(open ? path : null);
  return (
    <details onToggle={(e) => set(e.currentTarget.open)}>
      <summary>Lịch sử vấn đề</summary>
      {state}
      {data?.events.map((e) => (
        <p key={e.id}>
          {timestamp(e.occurredAt)} · #{e.actorId} · {e.action} · {e.reason}
        </p>
      ))}
    </details>
  );
}
