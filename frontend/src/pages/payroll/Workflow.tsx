import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes, organizationScope } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { post } from "../my-attendance/data";
import type { Context } from "./model";
import { active, type Header, type Run, type Receipt } from "./runModel";
const actions = {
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
  const { can } = useAuth();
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
      {op && (
        <Command
          title={actions[op][0] + " · #" + r.id}
          close={() => set(null)}
          done={ctx.done}
          submit={async (_, requestKey, reason) => {
            const result = await post<Receipt>(ctx.path + "/runs/" + op, {
              requestKey,
              reason,
              expectedRevision: h.revision,
              expectedSnapshotVersion: h.snapshotVersion,
              expectedRunVersion: r.version,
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
        </Command>
      )}
    </div>
  );
}
