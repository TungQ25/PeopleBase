import { Check, Correction, type CorrectionSource } from "./Reconciliation";
import { nonSelfScopes } from "../../routes/permissions";
import { Action, Buttons, PersonalAction, type Choice } from "./Actions";
import { Draft, Submit } from "./Draft";
import { PersonalDraft } from "./PersonalDraft";
import { PersonalDetailContent } from "./PersonalDetailContent";
import { useAuth } from "../../context/AuthContext";
import { useState } from "react";
import { Modal } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import {
  operations,
  stepLabels,
  path,
  units,
  type Details,
  type Context,
} from "./data";
import { date } from "../my-attendance/format";
export function Detail(ctx: Context & { id: number; close: () => void }) {
  const { can, account } = useAuth();
  const mayDraft = ctx.management
    ? account?.employeeId !== ctx.employee &&
      can("leave.create_for_others", nonSelfScopes)
    : can("leave.create", ["SELF"]);
  const [source, select] = useState<CorrectionSource>();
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
        ctx={ctx}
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
    <Modal title="Chi tiết đơn nghỉ" containerClassName="management-leave-dialog" onClose={ctx.close}>
      <div className="personal-leave-form">
        {state}
        {data && (
          <>
            <PersonalDetailContent data={data} creator={account?.fullName} employee={ctx.employeeLabel ?? "Nhân viên #" + ctx.employee} />
            {data.routing.length > 0 && <section className="personal-leave-detail-section" aria-label="Lịch sử đổi người duyệt">
              <h3>Lịch sử đổi người duyệt</h3>
              {data.routing.map((event,index) => <div className="personal-leave-history-item" key={index}>
                <strong>{stepLabels[event.step] ?? event.step}</strong>
                <p>{event.previous ? "Tài khoản #" + event.previous : "Chưa phân công"} → Tài khoản #{event.alternate}</p>
                <p>{timestamp(event.at,data.timezone)} · Tài khoản #{event.actor} · {event.reason}</p>
              </div>)}
            </section>}
            {data.corrections.length > 0 && <section className="personal-leave-detail-section" aria-label="Lịch sử hiệu chỉnh ca">
              <h3>Lịch sử hiệu chỉnh ca</h3>
              {data.corrections.map((entry) => <div className="personal-leave-history-item" key={entry.revision}>
                <strong>Phiên {entry.revision} · {timestamp(entry.recordedAt,data.timezone)}</strong>
                <p>{date(entry.before.date)} · {units[entry.before.unit]} → {date(entry.after.date)} · {units[entry.after.unit]}</p>
                <p>{entry.reason}</p>
              </div>)}
            </section>}
            <section className="personal-leave-detail-section" aria-label="Lịch sử xử lý">
              <h3>Lịch sử xử lý</h3>
              {data.events.length ? data.events.map((event,index) => (
                <p key={index}>{timestamp(event.recordedAt,data.timezone)} · {operations[event.operation] ?? event.operation}</p>
              )) : <p>Chưa có sự kiện xử lý.</p>}
            </section>
            <Check ctx={ctx} data={data} allow={allow} select={select} />
            <Buttons ctx={ctx} data={data} pick={pick} />
            <div className="ws-tools personal-leave-editor-actions">
              <button type="button" className="button button-secondary" data-cancel onClick={ctx.close}>Quay lại</button>
              {editable && (
                <>
                  <button type="button" className="button button-secondary" onClick={() => choose("edit")}>Sửa nháp</button>
                  <button type="button" className="button button-primary" onClick={() => choose("submit")}>Gửi duyệt</button>
                </>
              )}
            </div>
          </>
        )}
      </div>
    </Modal>
  );
}
