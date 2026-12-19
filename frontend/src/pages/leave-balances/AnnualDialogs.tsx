import { useState } from "react";
import { ApiRequestError } from "../../api/client";
import { Alert } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import type { Employee, PageResult } from "../../types";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post, useData } from "../my-attendance/data";
import { date, nextDate } from "../my-attendance/format";
import { employeeLabel } from "./assignmentData";
import {
  annualUrl, days, readAdjustment, signedDays,
  type AnnualBalance, type AnnualDecision, type AnnualEntry, type AnnualSelection, type AnnualWorkspace,
} from "./annualData";
import type { Props } from "./Policies";

const labels: Record<string, string> = {
  reason: "Lý do", businessDate: "Ngày nghiệp vụ", days: "Số ngày", evidenceAssetId: "ID chứng từ", entryNo: "Giao dịch gốc",
};

function commandError(error: unknown): never {
  if (error instanceof ApiRequestError && Object.keys(error.fieldErrors).length) {
    throw new Error(Object.entries(error.fieldMessages)
      .map(([key, value]) => (labels[key] ?? key) + " – " + value).join(" "), { cause: error });
  }
  throw error;
}

export function AnnualInitialize({ initial, close, done, opened }: {
  initial?: AnnualSelection;
  close: () => void;
  done: Props["done"];
  opened: (selection: AnnualSelection) => void;
}) {
  const { can } = useAuth();
  const directory = can("employee.view");
  const [draftQuery, setDraftQuery] = useState("");
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(0);
  const [person, setPerson] = useState(initial ? String(initial.id) : "");
  const [start, setStart] = useState(initial?.start ?? "");
  const list = useData<PageResult<Employee>>(directory && !initial
    ? "/api/employees?size=10&page=" + page + "&search=" + encodeURIComponent(search)
    : null);
  const id = Number(person);
  const selection = Number.isSafeInteger(id) && id > 0 && start ? { id, start } : null;
  const context = useData<AnnualWorkspace>(selection ? annualUrl(selection) + "/workspace" : null);
  const policy = context.data?.policy;

  return (
    <Command title="Khởi tạo quỹ phép năm" containerClassName="leave-policy-dialog" close={close} done={done}
      cancelLabel="Hủy" submitLabel="Khởi tạo quỹ"
      submitDisabled={!selection || !context.data || Boolean(context.data.initializationBlocker)}
      submit={async (_, requestKey, reason) => {
        if (!selection || !context.data || context.data.initializationBlocker)
          throw new Error("Cần xác minh nhân viên, kỳ phép và chính sách trước khi khởi tạo.");
        try {
          const result = await post<AnnualDecision>(annualUrl(selection) + "/initialize", { requestKey, reason });
          opened(selection);
          return "Đã khởi tạo quỹ phép. Khả dụng " + days(result.available) + ".";
        } catch (error) {
          return commandError(error);
        }
      }}>
      {initial ? (
        <label>
          Nhân viên
          <input value={context.data ? employeeLabel(context.data.employee) : "Nhân viên #" + id} readOnly />
        </label>
      ) : directory ? (
        <>
          <div className="leave-assignment-toolbar">
            <label>
              Tìm nhân viên
              <input type="search" value={draftQuery} maxLength={150}
                placeholder="Tên hoặc mã nhân viên" onChange={(event) => setDraftQuery(event.target.value)} />
            </label>
            <button type="button" className="button button-secondary" onClick={() => {
              setSearch(draftQuery.trim());
              setPage(0);
              setPerson("");
            }}>Tìm kiếm</button>
          </div>
          {list.state}
          <label>
            Nhân viên
            <select value={person} onChange={(event) => setPerson(event.target.value)} required>
              <option value="">Chọn nhân viên</option>
              {list.data?.items.map((employee) => (
                <option key={employee.id} value={employee.id}>{employee.fullName} · {employee.employeeCode}</option>
              ))}
            </select>
          </label>
          {list.data && list.data.total > list.data.size && (
            <div className="leave-assignment-toolbar">
              <button type="button" className="text-button" disabled={page === 0} onClick={() => {
                setPage(page - 1); setPerson("");
              }}>Nhân viên trang trước</button>
              <button type="button" className="text-button" disabled={(page + 1) * list.data.size >= list.data.total} onClick={() => {
                setPage(page + 1); setPerson("");
              }}>Nhân viên trang sau</button>
            </div>
          )}
        </>
      ) : (
        <label>
          ID nhân viên
          <input type="number" min="1" step="1" value={person} required onChange={(event) => setPerson(event.target.value)} />
        </label>
      )}
      <label>
        Ngày đầu năm phép
        <DateTimeField defaultValue={initial?.start} onValue={setStart} required />
      </label>
      {context.state}
      {context.data && (
        <>
          <label>
            Chính sách đối chiếu
            <input value={policy ? policy.name + " · " + policy.code + " · Phiên " + policy.revisionNo : "Chưa xác minh"} readOnly />
          </label>
          {policy && <p>Ngày đối chiếu {date(policy.basisDate)}.</p>}
          {context.data.initializationBlocker && <Alert type="warning">{context.data.initializationBlocker}</Alert>}
        </>
      )}
      <Alert type="info">Quỹ mới có số dư bằng 0. Phép tích lũy và chuyển năm được ghi qua các nghiệp vụ riêng.</Alert>
    </Command>
  );
}

export function AnnualAdjustment({ workspace, balance, entry, close, done }: {
  workspace: AnnualWorkspace;
  balance: AnnualBalance;
  entry?: AnnualEntry;
  close: () => void;
  done: Props["done"];
}) {
  const initialDay = workspace.businessDate >= workspace.nextYearStart
    ? nextDate(workspace.nextYearStart, -1)
    : workspace.businessDate >= workspace.yearStart ? workspace.businessDate : "";
  const [day, setDay] = useState(initialDay);
  const [input, setInput] = useState("");
  const delta = entry ? -entry.amount : readAdjustment(input);
  const after = delta === null ? null : balance.available + delta;
  const negative = after !== null && after < 0;
  const validDay = Boolean(day) && day >= workspace.yearStart && day < workspace.nextYearStart && day <= workspace.businessDate;
  const url = annualUrl({ id: workspace.employee.id, start: workspace.yearStart });
  const title = entry ? (entry.kind === "ACCRUAL" ? "Đảo tích lũy" : "Đảo điều chỉnh") : "Điều chỉnh quỹ phép";
  return (
    <Command title={title} containerClassName="leave-policy-dialog" close={close} done={done} cancelLabel="Hủy"
      submitLabel={entry ? title : "Lưu điều chỉnh"} submitDisabled={delta === null || negative || (!entry && !validDay)}
      submit={async (form, requestKey, reason) => {
        const evidenceAssetId = Number(field(form, "asset"));
        if (!Number.isSafeInteger(evidenceAssetId) || evidenceAssetId < 1)
          throw new Error("Cần ID chứng từ hợp lệ.");
        try {
          const result = await post<AnnualDecision>(url + (entry ? "/reversals" : "/adjustments"), {
            requestKey, reason, evidenceAssetId,
            ...(entry ? { entryNo: entry.entryNo } : { businessDate: day, days: delta }),
          });
          return title + " thành công · Giao dịch #" + result.entryNo + " · Khả dụng " + days(result.available) + ".";
        } catch (error) {
          return commandError(error);
        }
      }}
      afterReason={<Alert type="info">Hệ thống kiểm lại số dư khi ghi. Mỗi thao tác tạo một giao dịch mới và lưu lịch sử quỹ.</Alert>}>
      <div className="annual-dialog-context">
        <span>{entry ? "Giao dịch gốc" : "Quỹ phép"}</span>
        <p>{entry ? "#" + entry.entryNo + " · " + employeeLabel(workspace.employee)
          : employeeLabel(workspace.employee) + " · " + date(workspace.yearStart)}</p>
      </div>
      <dl className="annual-preview">
        {entry && <>
          <div><dt>Giao dịch gốc</dt><dd>{signedDays(entry.amount)}</dd></div>
          <div><dt>Bút toán đảo</dt><dd>{signedDays(-entry.amount)}</dd></div>
        </>}
        <div><dt>Khả dụng hiện tại</dt><dd>{days(balance.available)}</dd></div>
        <div><dt>Khả dụng dự kiến</dt><dd>{after === null ? "—" : days(after)}</dd></div>
      </dl>
      {!entry && (
        <>
          <label>
            Số ngày tăng (+) hoặc giảm (−)
            <input inputMode="decimal" maxLength={12} placeholder="Ví dụ +1,5 hoặc −0,5"
              value={input} onChange={(event) => setInput(event.target.value)} required />
          </label>
          {input && delta === null && <Alert type="warning">Nhập số khác 0 theo bước 0,5 ngày, tối đa tám chữ số phần nguyên.</Alert>}
          <label>
            Ngày nghiệp vụ
            <DateTimeField defaultValue={initialDay} onValue={setDay} required />
          </label>
          {day && !validDay && <Alert type="warning">Chọn ngày trong năm phép và không sau ngày nghiệp vụ hiện tại.</Alert>}
        </>
      )}
      {negative && <Alert type="warning">Số dư khả dụng dự kiến bị âm. Hãy kiểm tra lại giao dịch.</Alert>}
      <label>
        ID chứng từ đã lưu
        <input name="asset" type="number" min="1" max={Number.MAX_SAFE_INTEGER} step="1" required />
      </label>
    </Command>
  );
}
