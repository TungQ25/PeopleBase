import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes, organizationScope } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { post } from "../my-attendance/data";
import type { Context } from "./model";
import { active, type Header, type Run, type Receipt } from "./runModel";
const actions = {
  reject: [
    "Từ chối",
    "Giữ bản chụp đã khóa và lịch sử. Mở khóa rồi khóa lại trước khi tính phiên mới.",
  ],
  approve: [
    "Duyệt bảng lương",
    "Chốt lần tính này. Sau duyệt chỉ đối soát riêng, không sửa bảng gốc.",
  ],
  review: [
    "Gửi rà soát",
    "Chuyển bảng lương sang chờ duyệt. Kiểm tra vấn đề và thực nhận trước khi gửi.",
  ],
  recalculation: [
    "Tính lại",
    "Giữ lịch sử và mở khóa đầu vào. Kiểm tra nguồn, khóa lại rồi tính chính thức để tạo phiên mới.",
  ],
};
export function Workflow({ ctx, h, r }: { ctx: Context; h: Header; r: Run }) {
  const { can, account } = useAuth();
  const [op, set] = useState<keyof typeof actions | null>(null);
  if (!active(h, r)) return null;
  function button(key: keyof typeof actions) {
    return (
      <button className="button button-secondary" onClick={() => set(key)}>
        {actions[key][0]}
      </button>
    );
  }
  return (
    <div className="ws-tools">
      {can("payroll.recalculate", nonSelfScopes) &&
        can("payroll.unlock_input", organizationScope) &&
        button("recalculation")}
      {h.status === "CALCULATED" &&
        can("payroll.review", nonSelfScopes) &&
        button("review")}
      {h.status === "IN_REVIEW" && (
        <>
          {can("payroll.review", nonSelfScopes) && button("reject")}
          {can("payroll.approve", nonSelfScopes) &&
            (account &&
            account.accountId !== r.calculatedById &&
            account.accountId !== r.reviewedById ? (
              button("approve")
            ) : (
              <p>Cần người duyệt độc lập với người tính và rà soát.</p>
            ))}
        </>
      )}
      {op && (
        <Command
          title={actions[op][0] + " · #" + r.id}
          close={() => set(null)}
          done={ctx.done}
          submit={async (form, requestKey, reason) => {
            const result = await post<Receipt>(ctx.path + "/runs/" + op, {
              requestKey,
              reason,
              expectedRevision: h.revision,
              expectedSnapshotVersion: h.snapshotVersion,
              expectedRunVersion: r.version,
              evidenceAssetId:
                op === "approve" ? Number(form.get("proof")) : undefined,
            });
            if (!result.accepted)
              throw Error(
                "Bị chặn · " +
                  result.blocker +
                  ". Tải lại kỳ để kiểm tra vấn đề.",
              );
            return "Đã xử lý #" + r.id + " · " + result.status;
          }}
        >
          <p>{actions[op][1]}</p>
          {op === "approve" && (
            <label>
              ID chứng từ quyết định của người duyệt
              <input name="proof" type="number" min="1" required />
            </label>
          )}
        </Command>
      )}
    </div>
  );
}
