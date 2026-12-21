import { useState } from "react";
import { ApiRequestError } from "../../api/client";
import { Alert } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes, organizationScope } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { post, useData } from "../my-attendance/data";
import { labels, money, type Context } from "./model";
import { active, canSubmitDecision, matchesDecisionReceipt, sameRunReview,
  type DecisionAction, type DecisionCheck, type Header, type Run, type Receipt } from "./runModel";

const decisions = {
  review: { title: "Gửi rà soát", confirm: "Ghi nhận rà soát và trình duyệt",
    prompt: "Ghi người rà soát và chuyển đúng phiên này sang Chờ duyệt." },
  reject: { title: "Từ chối", confirm: "Từ chối phiên tính",
    prompt: "Phiên sẽ chuyển sang Đã thay thế và vẫn xem được trong lịch sử. Mở khóa rồi khóa lại để tạo bản chụp cho lần tính tiếp theo." },
  approve: { title: "Duyệt bảng lương", confirm: "Phê duyệt phiên này",
    prompt: "Phiên được duyệt trở thành kết quả gốc của kỳ. Điều chỉnh phát sinh đi theo quy trình đối soát và bàn giao tài chính." },
};

export function Workflow({ ctx, h, r, done, openIssues }: {
  ctx: Context; h: Header; r: Run; done: Context["done"]; openIssues: () => void;
}) {
  const { can } = useAuth();
  const [op, set] = useState<DecisionAction | "recalculation" | null>(null);
  if (!active(h, r)) return null;
  return (
    <div className="ws-tools">
      {can("payroll.recalculate", nonSelfScopes) && can("payroll.unlock_input", organizationScope) &&
        <button type="button" className="button button-secondary" onClick={() => set("recalculation")}>Tính lại</button>}
      {h.status === "CALCULATED" && can("payroll.review", nonSelfScopes) &&
        <button type="button" className="button button-secondary" onClick={() => set("review")}>{decisions.review.title}</button>}
      {h.status === "IN_REVIEW" && can("payroll.review", nonSelfScopes) &&
        <button type="button" className="button button-secondary" onClick={() => set("reject")}>{decisions.reject.title}</button>}
      {h.status === "IN_REVIEW" && can("payroll.approve", nonSelfScopes) &&
        <button type="button" className="button button-primary" onClick={() => set("approve")}>{decisions.approve.title}</button>}
      {op === "recalculation" ? (
        <Command title={"Tính lại · #" + r.id} containerClassName="pr-period-dialog"
          submitLabel="Mở lại đầu vào để tính lại" close={() => set(null)} done={done}
          submit={async (_, requestKey, reason) => {
            const receipt = await post<Receipt>(ctx.path + "/runs/recalculation", {
              requestKey, reason, expectedRevision: h.revision,
              expectedSnapshotVersion: h.snapshotVersion, expectedRunVersion: r.version,
            });
            if (!receipt.accepted) throw Error("Bị chặn · " + receipt.blocker + ". Tải lại kỳ để kiểm tra vấn đề.");
            return `Đã mở lại kỳ. Phiên ${r.version} vẫn xem được trong lịch sử.`;
          }}>
          <RunFacts header={h} run={r} />
          <p>Phiên đang dùng sẽ chuyển sang Đã thay thế. Kỳ trở về Đang mở để kiểm tra và khóa lại đầu vào.
            Sau khi có bản chụp mới, tính thử rồi ghi phiên mới.</p>
        </Command>
      ) : op && (
        <RunDecision ctx={ctx} header={h} run={r} action={op} close={() => set(null)} done={done}
          openIssues={() => { set(null); openIssues(); }} />
      )}
    </div>
  );
}

function RunDecision({ ctx, header, run, action, close, done, openIssues }: {
  ctx: Context; header: Header; run: Run; action: DecisionAction;
  close: () => void; done: Context["done"]; openIssues: () => void;
}) {
  const [stale, invalidate] = useState(false);
  const { data, state } = useData<DecisionCheck>(
    `${ctx.path}/runs/${run.version}/decision-check?action=${action.toUpperCase()}`,
  );
  const check = data && sameRunReview(header, run, data) && data.action === action.toUpperCase() ? data : undefined;
  const ready = !!check && canSubmitDecision(header, run, action, check) && !stale;
  const config = decisions[action];
  return (
    <Command title={config.title + " · Phiên " + run.version} containerClassName="pr-period-dialog"
      submitLabel={config.confirm} cancelLabel="Quay lại" close={close} done={done}
      submitDisabled={!ready} hideReason={!ready && !stale} clearErrorOnEdit={!stale}
      submit={async (form, requestKey, reason) => {
        try {
          const proof = action === "approve" ? Number(form.get("proof")) : undefined;
          if (proof !== undefined && (!Number.isSafeInteger(proof) || proof < 1)) throw Error("ID chứng từ phải là số nguyên dương.");
          const receipt = await post<Receipt>(ctx.path + "/runs/" + action, {
            requestKey, reason, expectedRevision: header.revision, expectedSnapshotVersion: run.snapshotVersion,
            expectedRunVersion: run.version, evidenceAssetId: proof,
          });
          if (!matchesDecisionReceipt(header, run, action, receipt)) {
            invalidate(true);
            throw Error("Phản hồi chưa xác nhận đúng phiên. Tải lại kỳ để kiểm tra kết quả.");
          }
          if (action === "review") return receipt.blocker === "NO_ELIGIBLE_APPROVER"
            ? `Đã trình duyệt phiên ${run.version}. Đang chờ người duyệt độc lập đủ quyền.`
            : `Đã ghi nhận rà soát và trình duyệt phiên ${run.version}.`;
          return action === "reject" ? `Đã từ chối phiên ${run.version}. Phiên vẫn xem được trong lịch sử.`
            : `Đã phê duyệt phiên ${run.version} theo bản chụp #${run.snapshotId}.`;
        } catch (error) {
          if (error instanceof ApiRequestError && error.status === 409) invalidate(true);
          throw error;
        }
      }}>
      <RunFacts header={header} run={run} fingerprint={check?.fingerprint} />
      <p className="pr-note">{config.prompt}</p>
      {state}
      {data && !check && <Alert>Kỳ, phiên hoặc bản chụp đã thay đổi. Tải lại kỳ trước khi quyết định.</Alert>}
      {stale && <Alert type="warning">Kết quả kiểm tra đã hết hiệu lực. Tải lại kỳ và kiểm ngoại lệ trước khi gửi lại.</Alert>}
      {check && action === "approve" && (
        <>
          <dl className="pr-period-facts pr-source-cards">
            <div><dt>Người rà soát</dt><dd>{run.reviewedById ? "Tài khoản #" + run.reviewedById : "Chưa ghi nhận"}</dd></div>
            <div><dt>Thực nhận toàn kỳ</dt><dd>{money(run.net)}</dd></div>
            <div><dt>Vấn đề chặn duyệt</dt><dd>{check.blockingIssueCount ?? "Chưa xác minh"}</dd></div>
          </dl>
          {!check.independent && <Alert type="warning">Cần người duyệt độc lập với người chuẩn bị đầu vào,
            người tính và người rà soát, đồng thời nằm ngoài danh sách nhận lương của phiên.</Alert>}
          {!!check.blockingIssueCount && <Alert type="warning">Cần xử lý ngoại lệ trước khi duyệt.</Alert>}
          {(ready || stale) && (
            <label>ID chứng từ quyết định của người duyệt<input name="proof" type="number" min="1" step="1" required /></label>
          )}
        </>
      )}
      {(!ready || action === "approve") && (
        <div className="ws-tools">
          <button type="button" className="text-button" onClick={openIssues}>Xem ngoại lệ</button>
          {!ready && <button type="button" className="text-button" onClick={() => { close(); done(""); }}>Tải lại kỳ</button>}
        </div>
      )}
    </Command>
  );
}

function RunFacts({ header, run, fingerprint }: { header: Header; run: Run; fingerprint?: string }) {
  return (
    <dl className="pr-period-facts pr-source-cards">
      <div><dt>Trạng thái kỳ</dt><dd>{labels[header.status] ?? header.status}</dd></div>
      <div><dt>Phiên đang dùng</dt><dd>Phiên {run.version} · #{run.id}</dd></div>
      <div><dt>Bản chụp của phiên</dt><dd>#{run.snapshotId} · Phiên {run.snapshotVersion}</dd></div>
      {fingerprint && <div><dt>Dấu vân tay bản chụp</dt><dd><code>{fingerprint}</code></dd></div>}
    </dl>
  );
}
