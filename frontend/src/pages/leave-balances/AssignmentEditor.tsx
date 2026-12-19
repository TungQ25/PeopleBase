import { useState } from "react";
import { ApiRequestError } from "../../api/client";
import { Alert } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { Command } from "../attendance/Command";
import { post, useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import {
  assignmentUrl, employeeLabel, isEffective, policyLabel,
  type AssignmentAction, type AssignmentWorkspace,
} from "./assignmentData";
import type { Props } from "./Policies";

const labels = {
  assign: "Phân công chính sách",
  replace: "Thay thế chính sách",
  close: "Ngừng áp dụng chính sách",
};
const fieldLabels: Record<string, string> = {
  effectiveFrom: "Hiệu lực từ",
  effectiveTo: "Ngừng áp dụng từ",
  policyId: "Chính sách mới",
  reason: "Lý do",
};

export function AssignmentEditor({ workspace, action, minimumStart, close, done }: {
  workspace: AssignmentWorkspace;
  action: AssignmentAction;
  minimumStart?: string;
  close: () => void;
  done: Props["done"];
}) {
  const closing = action.mode === "close";
  const old = action.mode === "assign" ? undefined : action.row;
  const current = old ?? workspace.timeline.find(({ assignment }) => isEffective(assignment, workspace.businessDate));
  const initialDate = action.mode === "assign" && minimumStart && minimumStart > workspace.businessDate
    ? minimumStart
    : old && workspace.businessDate <= old.assignment.effectiveFrom ? "" : workspace.businessDate;
  const [day, setDay] = useState(initialDate);
  const [policy, setPolicy] = useState("");
  const endpoint = assignmentUrl(workspace.employee.id);
  const validDay = Boolean(day) && day >= workspace.businessDate &&
    (!old || day > old.assignment.effectiveFrom) &&
    (action.mode !== "assign" || !minimumStart || day >= minimumStart);
  const review = useData<{ blockingReason: string | null }>(
    closing && validDay
      ? endpoint + "/" + action.row.assignment.id + "/deactivation-review?effectiveTo=" + day
      : null,
  );
  const choices = workspace.candidates.filter((item) =>
    item.effectiveFrom <= day && item.id !== old?.assignment.policyId,
  );
  const selected = choices.find((item) => String(item.id) === policy);

  return (
    <Command title={labels[action.mode]} containerClassName="leave-policy-dialog" close={close} done={done}
      submitLabel={closing ? "Ngừng áp dụng" : action.mode === "replace" ? "Thay thế" : "Phân công"} cancelLabel="Hủy"
      submitDisabled={!validDay || (closing ? !review.data || Boolean(review.data.blockingReason) : !selected)}
      afterReason={!closing && (
        <Alert type="info">
          {action.mode === "replace"
            ? "Chính sách cũ áp dụng đến trước ngày thay thế. Hệ thống xác minh lại khi đến ngày hiệu lực và giữ số dư đã tích lũy cùng dữ liệu đã lưu khi gửi đơn."
            : "Phân công áp dụng từ ngày đã chọn. Quỹ phép và các đơn đã gửi được giữ nguyên."}
        </Alert>
      )}
      submit={async (_, __, reason) => {
        try {
          if (action.mode === "close") {
            await post(endpoint + "/" + action.row.assignment.id + "/close", { effectiveTo: day, reason });
          } else {
            if (!selected) throw new Error("Vui lòng chọn chính sách có hiệu lực tại ngày đã nhập.");
            await post(endpoint, {
              policyId: selected.id,
              replacesAssignmentId: old?.assignment.id,
              effectiveFrom: day,
              reason,
            });
          }
          return labels[action.mode] + " thành công cho " + employeeLabel(workspace.employee) + ".";
        } catch (error) {
          if (error instanceof ApiRequestError && Object.keys(error.fieldErrors).length) {
            throw new Error(Object.entries(error.fieldMessages)
              .map(([key, value]) => (fieldLabels[key] ?? key) + " – " + value).join(" "), { cause: error });
          }
          throw error;
        }
      }}>
      <label>
        Nhân viên
        <input value={employeeLabel(workspace.employee)} readOnly />
      </label>
      <label>
        {closing ? "Phân công cần ngừng" : "Chính sách hiện tại"}
        <input value={current ? policyLabel(current.policy) : "Chưa có phân công đang áp dụng"} readOnly />
      </label>
      {closing && (
        <label>
          Chế độ
          <input value="Ngừng phân công, không thay thế" readOnly />
        </label>
      )}
      {!closing && (
        <label>
          Chính sách mới
          <select value={selected ? policy : ""} required onChange={(event) => setPolicy(event.target.value)}>
            <option value="">{choices.length ? "Chọn chính sách phép năm" : "Chưa có chính sách phù hợp tại ngày đã chọn"}</option>
            {choices.map((item) => <option key={item.id} value={item.id}>{policyLabel(item)}</option>)}
          </select>
        </label>
      )}
      <label>
        {closing ? "Ngừng áp dụng từ" : "Hiệu lực từ"}
        <DateTimeField defaultValue={initialDate} onValue={setDay} required />
      </label>
      {day && !validDay && (
        <Alert type="warning">
          {day < workspace.businessDate ? "Ngày hiệu lực không được trước ngày nghiệp vụ."
            : old ? "Chọn ngày sau " + date(old.assignment.effectiveFrom) + ", ngày bắt đầu của phân công hiện tại."
              : "Chọn ngày từ " + date(minimumStart ?? workspace.businessDate) + " trở đi."}
        </Alert>
      )}
      {closing && (
        <>
          {review.state}
          {review.data?.blockingReason ? <Alert type="warning">{review.data.blockingReason}</Alert>
            : review.data && <Alert type="info">Không còn đơn nghỉ tương lai đang chờ duyệt hoặc đã duyệt phụ thuộc vào lần gán này.</Alert>}
          <p>Phân công kết thúc trước ngày đã chọn. Đơn chờ duyệt cần được rút hoặc hủy theo quy trình. Đơn đã duyệt cần yêu cầu hủy phù hợp.</p>
        </>
      )}
    </Command>
  );
}
