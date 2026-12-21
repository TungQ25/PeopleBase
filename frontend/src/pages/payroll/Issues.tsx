import { useEffect, useRef, useState } from "react";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { post, useData } from "../my-attendance/data";
import { SnapshotDetail } from "./Snapshots";
import { snapshotSourceLabel } from "./inputTransitionModel";
import { gatesForIssue, issueActions, issueCodes, issueGates, issueQuery, issueStates, type Issue, type IssuePermissions } from "./issueModel";
import type { Context } from "./model";

type History = {
  periodId: number;
  periodStatus: string;
  currentRunId: number | null;
  items: Issue[];
  nextBeforeId: number | null;
};
type Event = {
  id: number;
  actorId: number;
  action: string;
  occurredAt: string;
  reason: string;
  evidenceAssetId: number | null;
};
type Detail = {
  periodId: number;
  issue: Issue;
  events: Event[];
  source: { snapshotId: number; snapshotVersion: number; kind: string | null } | null;
};
type Action = { kind: "resolve" | "waive"; issue: Issue } | { kind: "create"; run: number | null };

const titles = { create: "Ghi ngoại lệ", resolve: "Xác nhận xử lý", waive: "Miễn trừ" };
const eventNames: Record<string, string> = { OPEN: "Ghi ngoại lệ", RESOLVE: "Xác nhận xử lý", WAIVE: "Miễn trừ" };
const stageNames: Record<string, string> = {
  CALCULATION: "Tính lương", APPROVAL: "Duyệt", PAYMENT: "Chi trả", WARNING: "Rà soát",
};
const originNames: Record<string, string> = { SYSTEM: "Hệ thống", MANUAL: "Ghi thủ công", LEGACY: "Dữ liệu lịch sử" };
const issueName = (issue: Issue) => issueCodes[issue.code] ?? issue.code;
const issueContext = (issue: Issue) => (issue.runId == null ? "Toàn kỳ" : "Lần tính #" + issue.runId)
  + (issue.employeeId == null ? "" : " · Nhân viên #" + issue.employeeId);

function optionalId(form: FormData, key: string) {
  const raw = String(form.get(key) ?? "").trim();
  if (!raw) return null;
  const id = Number(raw);
  if (!/^\d+$/.test(raw) || !Number.isSafeInteger(id) || id < 1) throw Error("ID phải là số nguyên dương hợp lệ.");
  return id;
}

export function Issues({ ctx, openSources }: { ctx: Context; openSources: () => void }) {
  const [pages, page] = useState<number[]>([]);
  const [filterState, setState] = useState("");
  const [gate, setGate] = useState("");
  const [selected, select] = useState<number>();
  const [revision, reload] = useState(0);
  const [notice, notify] = useState("");
  const [op, set] = useState<Action | null>(null);
  const { can } = useAuth();
  const permissions = {
    resolve: can("payroll.resolve_issue", nonSelfScopes),
    review: can("payroll.review", nonSelfScopes),
    waive: can("payroll.waive_issue", nonSelfScopes),
  };
  const path = ctx.path + "/issues";
  const { data, state } = useData<History>(path + issueQuery(filterState, gate, pages.at(-1)), revision);
  const matches = data?.periodId === ctx.period.id && data.periodStatus === ctx.period.status;
  const canCreate = matches && permissions.resolve && !["APPROVED", "CLOSED"].includes(data.periodStatus);
  const proof = op?.kind === "waive" || (op?.kind === "resolve" && op.issue.code === "PAYMENT_REVIEW_REQUIRED");
  return (
    <section className="pr-periods" aria-label="Ngoại lệ kỳ lương">
      <div className="ws-tools">
        <h3>Ngoại lệ kỳ lương</h3>
        <button type="button" className="text-button" onClick={() => reload((n) => n + 1)}>Tải lại ngoại lệ</button>
        {canCreate && <button type="button" className="button button-primary"
          onClick={() => set({ kind: "create", run: data.currentRunId })}>{titles.create}</button>}
      </div>
      {notice && <Alert type="success" onClose={() => notify("")}>{notice}</Alert>}
      <div className="pr-period-filters" role="group" aria-label="Lọc ngoại lệ">
        <label>Trạng thái ngoại lệ
          <select value={filterState} onChange={(e) => { setState(e.target.value); page([]); select(undefined); }}>
            <option value="">Mọi trạng thái</option>
            {Object.entries(issueStates).map(([id, name]) => <option key={id} value={id}>{name}</option>)}
          </select>
        </label>
        <label>Điều kiện đang chặn
          <select value={gate} onChange={(e) => { setGate(e.target.value); page([]); select(undefined); }}>
            <option value="">Mọi điều kiện</option>
            {Object.entries(issueGates).map(([id, name]) => <option key={id} value={id}>{name}</option>)}
          </select>
        </label>
      </div>
      {state}
      {data && !matches && <Alert>Kỳ đã thay đổi. <button type="button" className="text-button"
        onClick={() => ctx.done("")}>Tải lại kỳ</button></Alert>}
      {matches && (
        <>
          {data.items.length ? (
            <div className="pr-period-table"><TableScroll label="Danh sách ngoại lệ"><table>
              <thead><tr><th scope="col">Ngoại lệ / Phạm vi</th><th scope="col">Trạng thái</th>
                <th scope="col">Điều kiện chặn</th><th scope="col">Nguồn / Hướng xử lý</th><th scope="col">Chi tiết</th></tr></thead>
              <tbody>{data.items.map((issue) => (
                <tr key={issue.id} className={selected === issue.id ? "pr-transition-current" : undefined}>
                  <th scope="row">#{issue.id} · {issueName(issue)}<small>{issueContext(issue)}</small></th>
                  <td>{issueStates[issue.state] ?? issue.state}{!issue.active && <small>Phiên đã thay thế</small>}</td>
                  <td><IssueGates issue={issue} /></td>
                  <td><IssueSourceSummary issue={issue} /></td>
                  <td><button type="button" className="text-button" aria-label={"Xem ngoại lệ #" + issue.id}
                    aria-pressed={selected === issue.id} onClick={() => select(issue.id)}>Xem</button></td>
                </tr>
              ))}</tbody>
            </table></TableScroll></div>
          ) : <EmptyState title={filterState || gate ? "Chưa có ngoại lệ khớp bộ lọc" : "Chưa ghi nhận ngoại lệ"}
            description={filterState || gate ? "Đổi trạng thái hoặc điều kiện chặn để mở rộng kết quả."
              : "Ngoại lệ toàn kỳ và từng lần tính sẽ xuất hiện tại đây."} />}
          {(pages.length > 0 || data.nextBeforeId != null) && <div className="ws-tools">
            <button type="button" className="text-button" disabled={!pages.length}
              onClick={() => { page(pages.slice(0, -1)); select(undefined); }}>Trang trước</button>
            <span aria-live="polite">Trang {pages.length + 1}</span>
            <button type="button" className="text-button" disabled={data.nextBeforeId == null} onClick={() => {
              if (data.nextBeforeId != null) { page([...pages, data.nextBeforeId]); select(undefined); }
            }}>Trang sau</button>
          </div>}
          {selected !== undefined && <IssueDetail key={selected} ctx={ctx} id={selected} revision={revision}
            permissions={permissions} openSources={openSources} close={() => select(undefined)} act={set} />}
        </>
      )}
      {op && <Command title={titles[op.kind]} containerClassName="pr-period-dialog" submitLabel={titles[op.kind]}
        cancelLabel="Quay lại" clearErrorOnEdit
        close={() => set(null)} done={(message) => { notify(message); reload((n) => n + 1); }}
        submit={async (form, requestKey, reason) => {
          let issue: Issue;
          if (op.kind === "create") {
            const details = String(form.get("details") ?? "").trim();
            if (!details) throw Error("Cần nhập nội dung ngoại lệ.");
            issue = await post<Issue>(path, {
              requestKey, reason, details, code: form.get("code"), runId: form.get("scope") === "run" ? op.run : null,
              employeeId: optionalId(form, "employee"), sourceReferenceId: optionalId(form, "source"),
            });
            page([]);
            setState("");
            setGate("");
            select(issue.id);
          } else {
            issue = await post<Issue>(path + "/" + op.issue.id + "/" + op.kind, {
              requestKey, reason, evidenceAssetId: optionalId(form, "proof"),
            });
          }
          return "Ngoại lệ #" + issue.id + " · " + (issueStates[issue.state] ?? issue.state);
        }}>
        {op.kind === "create" ? <CreateFields run={op.run} /> : <p>#{op.issue.id} · {issueName(op.issue)}</p>}
        {op.kind === "waive" && <p>Miễn trừ ghi chú rà soát cần chính sách đang hiệu lực và chứng từ quyết định hợp lệ.</p>}
        {proof && <label>ID chứng từ quyết định<input name="proof" type="number" min="1" step="1" required /></label>}
      </Command>}
    </section>
  );
}

function CreateFields({ run }: { run: number | null }) {
  return (
    <>
      {run == null ? <p>Phạm vi toàn kỳ</p> : <label>Phạm vi
        <select name="scope" defaultValue="run">
          <option value="run">Lần tính hiện hành #{run}</option><option value="period">Toàn kỳ</option>
        </select></label>}
      <label>Loại ngoại lệ<select name="code">
        <option value="REVIEW_NOTE">{issueCodes.REVIEW_NOTE}</option>
        <option value="PAYMENT_REVIEW_REQUIRED">{issueCodes.PAYMENT_REVIEW_REQUIRED}</option>
      </select></label>
      <label>ID nhân viên (tùy chọn)<input name="employee" type="number" min="1" step="1" /></label>
      <label>ID tham chiếu nguồn (tùy chọn)<input name="source" type="number" min="1" step="1" /></label>
      <label>Nội dung<textarea name="details" maxLength={2000} required /></label>
    </>
  );
}

function IssueGates({ issue }: { issue: Issue }) {
  const gates = gatesForIssue(issue);
  if (gates.length) return <ul className="pr-issue-gates">{gates.map((name) => <li key={name}>{name}</li>)}</ul>;
  if (!issue.active) return "Lịch sử";
  if (issue.state !== "OPEN") return issueStates[issue.state] ?? issue.state;
  return "Rà soát";
}

const issueDirections: Record<string, string> = {
  CALCULATION_BLOCKED: "Kiểm nguồn đầu vào và chạy lại theo bản chụp hợp lệ",
  SOURCE_STALE: "Đối chiếu nguồn với bản chụp của phiên tính",
  NEGATIVE_NET: "Rà soát thu nhập, khấu trừ và kết quả tính",
  ZERO_NET_REVIEW_REQUIRED: "Xác minh kết quả thực nhận bằng 0",
  NO_ELIGIBLE_APPROVER: "Kiểm tra quyền và tính độc lập của người duyệt",
  PAYMENT_REVIEW_REQUIRED: "Đối chiếu tại bước chi trả",
  REVIEW_NOTE: "Kiểm tra nội dung và chứng từ liên quan",
};

function IssueSourceSummary({ issue }: { issue: Issue }) {
  return (
    <>
      {issueDirections[issue.code] ?? (stageNames[issue.stage] ?? issue.stage)}
      {issue.sourceReferenceId != null && <small>Tham chiếu nguồn #{issue.sourceReferenceId}</small>}
    </>
  );
}

function IssueDetail({ ctx, id, revision, permissions, openSources, close, act }: {
  ctx: Context; id: number; revision: number; permissions: IssuePermissions; openSources: () => void;
  close: () => void; act: (value: Action) => void;
}) {
  const { data, state } = useData<Detail>(ctx.path + "/issues/" + id, revision);
  const [snapshot, showSnapshot] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => { if (!snapshot) heading.current?.focus(); }, [snapshot]);
  const matches = data?.periodId === ctx.period.id && data.issue.id === id;
  if (snapshot && matches && data.source) {
    return <SnapshotDetail ctx={ctx} path={ctx.path + "/snapshots"}
      row={{ snapshotId: data.source.snapshotId, version: data.source.snapshotVersion }} close={() => showSnapshot(false)}
      backLabel="Về chi tiết ngoại lệ" />;
  }
  return (
    <section className="pr-periods" aria-label="Chi tiết ngoại lệ">
      <div className="ws-tools">
        <h4 tabIndex={-1} ref={heading}>Ngoại lệ #{id}</h4>
        <button type="button" className="text-button" onClick={close}>Đóng chi tiết</button>
      </div>
      {state}
      {data && !matches && <Alert>Ngoại lệ hoặc kỳ không khớp. Tải lại để kiểm tra.</Alert>}
      {matches && <IssueFacts detail={data} status={ctx.period.status} permissions={permissions}
        openSources={openSources} openSnapshot={() => showSnapshot(true)} act={act} />}
    </section>
  );
}

function IssueFacts({ detail, status, permissions, openSources, openSnapshot, act }: {
  detail: Detail; status: string; permissions: IssuePermissions; openSources: () => void; openSnapshot: () => void;
  act: (value: Action) => void;
}) {
  const { issue, source, events } = detail;
  const actions = issueActions(issue, status, permissions);
  return (
    <>
      <dl className="pr-period-facts pr-source-cards">
        <div><dt>Ngoại lệ</dt><dd>{issueName(issue)}<small>{issue.code}</small></dd></div>
        <div><dt>Phạm vi</dt><dd>{issueContext(issue)}{!issue.active && <small>Phiên đã thay thế</small>}</dd></div>
        <div><dt>Trạng thái</dt><dd>{issueStates[issue.state] ?? issue.state}</dd></div>
        <div><dt>Điều kiện chặn</dt><dd><IssueGates issue={issue} /></dd></div>
        <div><dt>Ghi nhận</dt><dd>{originNames[issue.origin] ?? issue.origin}<small>{timestamp(issue.recordedAt)}</small></dd></div>
        <div><dt>Bản chụp liên quan</dt><dd>{source ? `#${source.snapshotId} · Phiên ${source.snapshotVersion}` : "Chưa có tham chiếu"}
          {source?.kind && <small>{snapshotSourceLabel(source.kind)}</small>}</dd></div>
      </dl>
      <div className="pr-box">
        <strong>Nội dung và hướng xử lý</strong>
        <div>{issue.details}</div>
        <div><IssueSourceSummary issue={issue} /></div>
        <div className="ws-tools">
          {source && <button type="button" className="text-button" onClick={openSnapshot}>Xem bản chụp nguồn</button>}
          {(issue.code === "CALCULATION_BLOCKED" || issue.code === "SOURCE_STALE") &&
            <button type="button" className="text-button" onClick={openSources}>Sang kiểm tra nguồn hiện hành</button>}
          {actions.resolve && <button type="button" className="button button-secondary"
            onClick={() => act({ kind: "resolve", issue })}>{titles.resolve}</button>}
          {actions.waive && <button type="button" className="button button-secondary"
            onClick={() => act({ kind: "waive", issue })}>{titles.waive}</button>}
        </div>
      </div>
      <h4>Lịch sử xử lý ngoại lệ</h4>
      {events.length ? <div className="pr-period-table"><TableScroll label="Các mốc xử lý ngoại lệ"><table>
        <thead><tr><th scope="col">Thời điểm</th><th scope="col">Thao tác</th><th scope="col">Người thực hiện</th>
          <th scope="col">Lý do</th><th scope="col">Chứng từ</th></tr></thead>
        <tbody>{events.map((event) => <tr key={event.id}>
          <td>{timestamp(event.occurredAt)}</td><th scope="row">{eventNames[event.action] ?? event.action}</th>
          <td>Tài khoản #{event.actorId}</td><td>{event.reason}</td>
          <td>{event.evidenceAssetId == null ? "—" : "#" + event.evidenceAssetId}</td>
        </tr>)}</tbody>
      </table></TableScroll></div> : <p>Chưa có sự kiện xử lý được lưu.</p>}
    </>
  );
}
