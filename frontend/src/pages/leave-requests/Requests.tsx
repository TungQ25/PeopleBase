import { Check, Correction, History } from "./Reconciliation";
import type { Shift } from "./data";
import { nonSelfScopes } from "../../routes/permissions";
import { Action, Buttons, PersonalAction, type Choice } from "./Actions";
import { Draft, Submit } from "./Draft";
import { PersonalDraft } from "./PersonalDraft";
import { PersonalDetailContent } from "./PersonalDetailContent";
import { useAuth } from "../../context/AuthContext";
import { useState } from "react";
import { Alert, Modal, Pagination } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { timestamp } from "../../utils/localDateTime";
import { date } from "../my-attendance/format";
import { useData } from "../my-attendance/data";
import {
  types,
  units,
  statuses,
  operations,
  path,
  type Details,
  type Summary,
  type Context,
} from "./data";
export function Requests(ctx: Context & { available?: string[] }) {
  const [creating, open] = useState(false);
  const { can, account } = useAuth();
  const mayDraft = ctx.management
    ? account?.employeeId !== ctx.employee &&
      can("leave.create_for_others", nonSelfScopes)
    : can("leave.create", ["SELF"]);
  const [query, set] = useState(""),
    [pages, turn] = useState<number[]>([]),
    [id, select] = useState(0),
    [error, fail] = useState("");
  const cursor = pages.at(-1);
  const { data, state } = useData<{
    items: Summary[];
    nextBeforeId: number | null;
  }>(
    path(ctx.employee) +
      "?limit=15&" +
      query +
      (cursor ? "&beforeId=" + cursor : ""),
    ctx.revision,
  );
  const next = data?.nextBeforeId;
  return (
    <div className="panel ws-panel">
      {mayDraft && (
        <button className="button button-primary" onClick={() => open(true)}>
          {ctx.management ? "Tạo hộ" : "Tạo đơn nghỉ"}
        </button>
      )}
      {creating && <Draft {...ctx} close={() => open(false)} />}
      <form
        className="ws-tools"
        onSubmit={(e) => {
          e.preventDefault();
          const params = new URLSearchParams();
          new FormData(e.currentTarget).forEach((v, k) => {
            if (v) params.set(k, String(v));
          });
          if ((params.get("from") ?? "") > (params.get("to") ?? "9999-12-31"))
            return fail("Ngày kết thúc phải từ ngày bắt đầu trở đi.");
          fail("");
          set(params.toString());
          turn([]);
        }}
      >
        <label>
          Từ ngày
          <DateTimeField name="from" />
        </label>
        <label>
          Đến ngày
          <DateTimeField name="to" />
        </label>
        <label>
          Loại nghỉ
          <select name="leaveType">
            <option value="">Tất cả</option>
            {Object.entries(types).map(([v, t]) => (
              <option key={v} value={v}>
                {t}
              </option>
            ))}
          </select>
        </label>
        <label>
          Trạng thái
          <select name="status">
            <option value="">Tất cả</option>
            {["DRAFT", "PENDING", "APPROVED", "REJECTED", "CANCELLED"].map(
              (v) => (
                <option key={v} value={v}>
                  {statuses[v]}
                </option>
              ),
            )}
          </select>
        </label>
        <button className="button button-secondary">Lọc đơn</button>
      </form>
      {error && <Alert>{error}</Alert>}
      {state}
      {data && !data.items.length && <p>Không có đơn phù hợp.</p>}
      {data?.items.map((r) => (
        <div className="am-line" key={r.id}>
          <span>
            <strong>{r.requestCode}</strong> · {types[r.leaveType]} ·{" "}
            {r.requestedDays} ngày
            <br />
            {date(r.firstDate)} – {date(r.lastDate)}
          </span>
          <b>{statuses[r.status] ?? r.status}</b>
          <button className="text-button" onClick={() => select(r.id)}>
            Chi tiết
          </button>
        </div>
      ))}
      {(pages.length > 0 || next != null) && (
        <Pagination label="Phân trang đơn nghỉ"
          onPrevious={pages.length > 0 ? () => turn(pages.slice(0, -1)) : undefined}
          onNext={next != null ? () => turn([...pages, next]) : undefined}>
          Trang {pages.length + 1}
        </Pagination>
      )}
      {id > 0 && <Detail {...ctx} id={id} close={() => select(0)} />}
    </div>
  );
}
export function Detail(ctx: Context & { id: number; close: () => void }) {
  const { can, account } = useAuth();
  const mayDraft = ctx.management
    ? account?.employeeId !== ctx.employee &&
      can("leave.create_for_others", nonSelfScopes)
    : can("leave.create", ["SELF"]);
  const [source, select] = useState<Shift>();
  const [choice, pick] = useState<Choice>();
  const [personalAction, choosePersonalAction] = useState<"WITHDRAW" | "REQUEST_CANCEL">();
  const [mode, choose] = useState<"edit" | "submit">();
  const { data, state } = useData<Details>(
    path(ctx.employee) + "/" + ctx.id,
    ctx.revision,
  );
  const editable =
    data?.request.status === "DRAFT" && data.createdByMe && mayDraft;
  const allow =
    !!ctx.management &&
    ctx.employee !== account?.employeeId &&
    can("leave.correct_request", ["ORGANIZATION"]);
  if (data && source && allow)
    return (
      <Correction
        data={data}
        source={source}
        close={() => select(undefined)}
        ctx={{
          ...ctx,
          done: (s) => {
            ctx.close();
            ctx.done(s);
          },
        }}
      />
    );
  if (data && choice)
    return (
      <Action
        data={data}
        ctx={{
          ...ctx,
          done: (s) => {
            ctx.close();
            ctx.done(s);
          },
        }}
        choice={choice}
        close={() => pick(undefined)}
      />
    );
  if (data && !ctx.management && personalAction) return (
    <PersonalAction ctx={ctx} data={data} operation={personalAction} close={() => choosePersonalAction(undefined)} />
  );
  if (data && editable && mode) {
    if (!ctx.management && mode === "edit") return <PersonalDraft {...ctx} detail={data}
      close={() => choose(undefined)} done={(text) => { ctx.close(); ctx.done(text); }} />;
    const Comp = mode === "edit" ? Draft : Submit;
    return (
      <Comp
        {...ctx}
        close={() => choose(undefined)}
        done={(s) => {
          ctx.close();
          ctx.done(s);
        }}
        detail={data}
      />
    );
  }
  if (!ctx.management) return (
    <Modal title="Chi tiết đơn nghỉ" containerClassName="personal-leave-dialog" onClose={ctx.close}>
      <div className="personal-leave-form">
        {state}
        {data && (
          <>
            <PersonalDetailContent data={data} creator={account?.fullName} />
            <div className="ws-tools personal-leave-editor-actions">
              <button type="button" className="button button-secondary" data-cancel onClick={ctx.close}>Quay lại</button>
              {editable && (
                <>
                  <button type="button" className="button button-secondary" onClick={() => choose("edit")}>Sửa nháp</button>
                  <button type="button" className="button button-primary" onClick={() => choose("submit")}>Gửi duyệt</button>
                </>
              )}
              {data.personalActions?.canWithdraw && (
                <button type="button" className="button button-secondary" onClick={() => choosePersonalAction("WITHDRAW")}>Rút đơn</button>
              )}
              {data.personalActions?.canRequestCancellation && (
                <button type="button" className="button button-primary" onClick={() => choosePersonalAction("REQUEST_CANCEL")}>Yêu cầu hủy</button>
              )}
            </div>
          </>
        )}
      </div>
    </Modal>
  );
  return (
    <Modal
      title={
        "Đơn nghỉ #" +
        ctx.id +
        (ctx.management ? " · Nhân viên #" + ctx.employee : "")
      }
      onClose={ctx.close}
    >
      <div className="am-detail">
        {state}
        {data && (
          <>
            <h3>
              {types[data.request.leaveType]} · {statuses[data.request.status]}{" "}
              · {data.request.requestedDays} ngày
            </h3>
            <p>{data.reason}</p>
            {data.cancellations.map((c) => (
              <p key={c.id}>
                Yêu cầu hủy #{c.id} · {statuses[c.status] ?? c.status}
              </p>
            ))}
            {data.steps.map((s) => (
              <p key={s.workflowId}>
                #{s.workflowId} ·{" "}
                {s.code === "CANCELLATION" ? "Hủy · " + s.reason : s.code} ·{" "}
                {s.assigned
                  ? "Giao tài khoản #" + s.assigned
                  : s.code === "CANCELLATION"
                    ? "Theo quyền duyệt hủy"
                    : "Chưa phân công"}{" "}
                {s.blocked && "· Bị chặn"}
              </p>
            ))}
            {data.decisions.map((d, i) => (
              <p key={i}>
                {timestamp(d.decidedAt)} ·{" "}
                {operations[d.decision] ?? d.decision} · {d.reason}
              </p>
            ))}
            {editable && (
              <div className="ws-tools">
                <button
                  className="button button-secondary"
                  onClick={() => choose("edit")}
                >
                  Sửa nháp
                </button>
                <button
                  className="button button-primary"
                  onClick={() => choose("submit")}
                >
                  Gửi duyệt
                </button>
              </div>
            )}
            <Buttons ctx={ctx} data={data} pick={pick} />
            <h3>Ca đăng ký</h3>
            {data.shifts.map((s) => (
              <p key={s.scheduledShiftId}>
                {date(s.date)} · {units[s.unit]} · #{s.scheduledShiftId}
              </p>
            ))}
            <History data={data} />
            {ctx.management && (
              <Check ctx={ctx} data={data} allow={allow} select={select} />
            )}
            <h3>Lịch sử xử lý</h3>
            {data.events.map((v, i) => (
              <p key={i}>
                {timestamp(v.recordedAt)} ·{" "}
                {operations[v.operation] ?? v.operation} ·{" "}
                {statuses[v.status] ?? v.status}
              </p>
            ))}
          </>
        )}
      </div>
    </Modal>
  );
}
