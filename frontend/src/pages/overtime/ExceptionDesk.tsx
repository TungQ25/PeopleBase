import { useState } from "react";
import { EmptyState, Modal, Pagination, TableScroll } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { post, useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";

type Source = "OVERTIME" | "WORKFLOW" | "DEADLINE";
type Cursor = { source: Source; id: number };
type Issue = Cursor & {
  detailId: number | null; code: string; reason: string; blocking: boolean;
  createdAt: string; resolvedAt: string | null; resolutionReason: string | null;
};
type IssueRow = {
  employee: { id: number; code: string | null; name: string | null };
  requestId: number; requestCode: string; workDate: string | null;
  acknowledgementConfirmationId: number | null; issue: Issue;
};
type IssuePage = { items: IssueRow[]; next: Cursor | null };
const sources = { OVERTIME:"Đối soát tăng ca", WORKFLOW:"Luồng phê duyệt", DEADLINE:"Hạn xác nhận" };
const states = { BLOCKING:"Đang chặn", OPEN:"Cần kiểm tra", RESOLVED:"Đã xử lý" };
const labels: Record<string,string> = {
  CONFIRMATION_EXCEPTION:"Ngoại lệ căn cứ xác nhận",
  OVERDUE_CONFIRMATION:"Quá hạn xác nhận",
  LEAVE_OVERTIME_CONFLICT:"Trùng thời gian nghỉ phép",
  POLICY_LIMIT:"Vượt hạn mức tăng ca",
  COMPLIANCE:"Ngoại lệ tuân thủ",
  RESIGNATION_CONFLICT:"Xung đột nghỉ việc",
  OT_ELIGIBILITY:"Điều kiện phê duyệt",
};
const state = (issue: Issue) => issue.resolvedAt ? states.RESOLVED : issue.blocking ? states.BLOCKING : states.OPEN;
const identity = (issue: Issue) => (issue.source === "DEADLINE" ? "Khoảng #" : "Ngoại lệ #") + issue.id;
const evidenceLabels: Record<string,string> = {
  MISSING_OR_OUTSIDE:"Thiếu cặp chấm công hoặc cặp chấm công ngoài khung đã duyệt.",
  PARTIAL_COVERAGE:"Một phần thời gian chấm công nằm ngoài khung đã duyệt.",
  AMBIGUOUS:"Căn cứ chấm công có nhiều cách ghép.",
  "Confirmation deadline reached; authorized confirmation is still required":"Đã đến hạn. Cần người có thẩm quyền xác nhận.",
};

function issueEvidence(issue: Issue) {
  if (issue.code === "POLICY_LIMIT") {
    const match = /^Actual OT exceeds limit, version (\d+)$/.exec(issue.reason);
    if (match) return "Giờ thực tế vượt hạn mức ở phiên xác nhận " + match[1] + ".";
  }
  return evidenceLabels[issue.reason] ?? issue.reason;
}

export function ExceptionDesk({ revision, changed, openRequest }: {
  revision: number; changed: (message: string) => void; openRequest: (row: IssueRow) => void;
}) {
  const [search, find] = useState("");
  const [source, setSource] = useState("");
  const [status, setStatus] = useState("");
  const [pages, turn] = useState<Cursor[]>([]);
  const [selected, select] = useState<IssueRow>();
  const params = new URLSearchParams({ limit:"15" });
  if (search) params.set("search",search);
  if (source) params.set("source",source);
  if (status) params.set("state",status);
  const cursor = pages.at(-1);
  if (cursor) {
    params.set("beforeSource",cursor.source);
    params.set("beforeId",String(cursor.id));
  }
  const result = useData<IssuePage>("/api/overtime/management/issues?" + params,revision);
  return <>
    <div className="panel actual-ot-filters overtime-issue-filters">
      <form className="management-ot-target" onSubmit={(event) => {
        event.preventDefault();
        find(String(new FormData(event.currentTarget).get("search") ?? "").trim());
        turn([]);
      }}>
        <label>Tìm ngoại lệ<input type="search" name="search" maxLength={150} defaultValue={search} placeholder="Mã đơn, mã lỗi hoặc nhân viên" /></label>
        <button type="submit" className="button button-secondary">Tìm</button>
      </form>
      <label>Nguồn<select value={source} onChange={(event) => { setSource(event.target.value); turn([]); }}>
        <option value="">Tất cả</option>
        {Object.entries(sources).map(([key,label]) => <option key={key} value={key}>{label}</option>)}
      </select></label>
      <label>Trạng thái<select value={status} onChange={(event) => { setStatus(event.target.value); turn([]); }}>
        <option value="">Tất cả</option>
        {Object.entries(states).map(([key,label]) => <option key={key} value={key}>{label}</option>)}
      </select></label>
    </div>
    {result.state}
    {result.data && (result.data.items.length ? <div className="panel management-ot-list">
      <TableScroll label="Danh sách ngoại lệ tăng ca">
        <table>
          <thead><tr>{["Loại ngoại lệ","Nguồn / chi tiết","Trạng thái","Xử lý"].map((column) =>
            <th key={column} scope="col">{column}</th>)}</tr></thead>
          <tbody>{result.data.items.map((row) => {
            const issue = row.issue;
            return <tr key={issue.source + issue.id}>
              <td><strong>{labels[issue.code] ?? issue.code}</strong><small>{identity(issue)} · {issue.code}</small></td>
              <td>{sources[issue.source]} · {row.requestCode}
                <small>{row.employee.name ?? row.employee.code ?? "Nhân viên #" + row.employee.id}
                  {row.workDate && " · " + date(row.workDate)}</small></td>
              <td>{state(issue)}</td>
              <td><button type="button" className="text-button" onClick={() => select(row)}>
                {row.acknowledgementConfirmationId != null ? "Xử lý ngoại lệ" : "Xem ngoại lệ"}
              </button></td>
            </tr>;
          })}</tbody>
        </table>
      </TableScroll>
      <Pagination label="Phân trang ngoại lệ" onPrevious={pages.length ? () => turn(pages.slice(0,-1)) : undefined}
        onNext={result.data.next ? () => turn([...pages,result.data!.next!]) : undefined}>
        Trang {pages.length+1}
      </Pagination>
    </div> : <>
      <EmptyState title="Không có ngoại lệ phù hợp" description="Đổi bộ lọc để xem các ngoại lệ khác trong phạm vi được cấp." />
      {!!pages.length && <Pagination label="Phân trang ngoại lệ" onPrevious={() => turn(pages.slice(0,-1))}>Trang {pages.length+1}</Pagination>}
    </>)}
    {selected && <IssueDialog row={selected} close={() => select(undefined)} openRequest={() => {
      openRequest(selected);
      select(undefined);
    }} done={(text) => { turn([]); changed(text); }} />}
  </>;
}

function IssueDialog({ row, close, openRequest, done }: {
  row: IssueRow; close: () => void; openRequest: () => void; done: (text: string) => void;
}) {
  const { issue, acknowledgementConfirmationId } = row;
  const title = acknowledgementConfirmationId == null ? "Chi tiết ngoại lệ" : "Xử lý ngoại lệ";
  const details = <dl className="personal-ot-facts">
    <div><dt>Loại ngoại lệ</dt><dd>{labels[issue.code] ?? issue.code} · {identity(issue)}</dd></div>
    <div><dt>Nguồn</dt><dd><button type="button" className="text-button" onClick={openRequest}>{row.requestCode}</button>
      {row.workDate && " · " + date(row.workDate)}{issue.detailId && " · Khoảng #" + issue.detailId}</dd></div>
    <div><dt>Trạng thái</dt><dd>{state(issue)}</dd></div>
    <div><dt>Phát hiện lúc</dt><dd>{timestamp(issue.createdAt)}</dd></div>
    <div><dt>Căn cứ</dt><dd>{issueEvidence(issue)}</dd></div>
    {issue.resolvedAt && <div><dt>Kết quả xử lý</dt><dd>{issue.resolutionReason || "Đã đối soát tại nguồn"} · {timestamp(issue.resolvedAt)}</dd></div>}
  </dl>;
  if (acknowledgementConfirmationId == null) return <Modal title={title} containerClassName="management-ot-dialog" onClose={close}>
    <div className="personal-ot-detail">
      {details}
      {!issue.resolvedAt && <p>{issue.code === "POLICY_LIMIT"
        ? "Kiểm tra quyền xử lý, kỳ công và phiên xác nhận hiện hành."
        : "Mở đơn nguồn để kiểm tra hồ sơ phê duyệt hoặc đối soát khoảng đã duyệt."}</p>}
      <div className="ws-tools personal-ot-footer"><button type="button" className="button button-secondary" data-cancel onClick={close}>Đóng</button></div>
    </div>
  </Modal>;
  return <Command title={title} containerClassName="management-ot-dialog" close={close} done={done}
    submitLabel="Ghi nhận vượt hạn mức" submit={async (_,requestKey,reason) => {
      await post(`/api/overtime/employees/${row.employee.id}/requests/${row.requestId}/compensation`,{
        requestKey, reason, issueId:issue.id, operation:"ACKNOWLEDGE_LIMIT", confirmationIds:[acknowledgementConfirmationId],
      });
      return "Đã ghi nhận ngoại lệ #" + issue.id + ".";
    }}>
    {details}
    <p>Ghi nhận tuân thủ theo phiên xác nhận hiện hành. Giờ đã xác nhận và hạn mức được giữ nguyên.</p>
  </Command>;
}
