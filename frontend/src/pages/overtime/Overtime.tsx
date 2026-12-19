import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { PageHeader, Alert, Modal } from "../../components/Common";
import { post, useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { timestamp } from "../../utils/localDateTime";
import { seconds } from "../leave-balances/units";
import { states, types, type Order, type Row, type Context } from "./model";
import { Benefits } from "./Benefits";
import { History } from "./History";
import { Actual } from "./Actual";
import { Actions } from "./Actions";
import { Editor, Send } from "./Form";
import { Command } from "../attendance/Command";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "./ot.css";
import { EmployeePicker } from "../schedules/EmployeePicker";
import { nonSelfScopes } from "../../routes/permissions";
import { PersonalOvertime } from "./PersonalOvertime";
import { PersonalRequestContent } from "./PersonalRequestContent";
import { PersonalRequestEditor } from "./PersonalRequestEditor";
export default function Overtime({
  management = false,
}: {
  management?: boolean;
}) {
  const { account } = useAuth();
  if (management)
    return (
      <div
        className="ot"
        key={JSON.stringify([account?.accountId, account?.grants])}
      >
        <PageHeader
          title="Quản lý tăng ca"
          description="Chọn nhân viên để theo dõi đơn và xử lý tăng ca theo quyền."
        />
        <EmployeePicker>
          {(employee) => <List key={employee} employee={employee} management />}
        </EmployeePicker>
      </div>
    );
  return account?.employeeId ? <PersonalOvertime key={JSON.stringify([account.accountId,account.grants])}
    employee={account.employeeId} renderDetail={(id,ctx,write,cancel) =>
      <Detail id={id} ctx={ctx} write={write} beginCancel={cancel} />} /> : null;
}
function List({
  employee,
  management,
}: {
  employee: number;
  management: boolean;
}) {
  const { can, account } = useAuth(),
    url = "/api/overtime/employees/" + employee + "/requests";
  const [status, filter] = useState(""),
    [pages, page] = useState<number[]>([]),
    [revision, reload] = useState(0),
    [notice, show] = useState(""),
    [id, open] = useState<number>();
  const { data, state } = useData<{
    items: Row[];
    nextBeforeId: number | null;
  }>(
    url +
      "?limit=15" +
      (status ? "&status=" + status : "") +
      (pages.length ? "&beforeId=" + pages.at(-1) : ""),
    revision,
  );
  const ctx = {
    url,
    employee,
    management,
    close: () => open(undefined),
    done: (s: string) => {
      open(undefined);
      show(s);
      page([]);
      filter("");
      reload((n) => n + 1);
    },
  };
  const write = management
    ? account?.employeeId !== employee &&
      can("overtime.create_for_others", nonSelfScopes)
    : can("overtime.create", ["SELF"]);
  return (
    <section className="panel ws-panel">
      <div className="ws-tools">
        <label>
          Trạng thái
          <select
            value={status}
            onChange={(e) => {
              filter(e.target.value);
              page([]);
            }}
          >
            <option value="">Tất cả</option>
            {Object.entries(states).map(([k, v]) => (
              <option key={k} value={k}>
                {v}
              </option>
            ))}
          </select>
        </label>
        <button
          className="button button-secondary"
          onClick={() => {
            show("");
            reload((n) => n + 1);
          }}
        >
          Tải lại
        </button>
        {write && (
          <button className="button button-primary" onClick={() => open(0)}>
            {management ? "Tạo hộ" : "Tạo đơn tăng ca"}
          </button>
        )}
      </div>
      {notice && <Alert type="success">{notice}</Alert>}
      {state}
      {data && (
        <>
          {!data.items.length ? (
            <p>Không có đơn phù hợp.</p>
          ) : (
            data.items.map((r) => (
              <div key={r.id} className="ot-row">
                <div>
                  <strong>
                    #{r.id} · {date(r.firstDate)}
                    {r.lastDate !== r.firstDate ? " – " + date(r.lastDate) : ""}
                  </strong>
                  <p>
                    {states[r.status]}{" "}
                    {r.overdue > 0 && " · Quá hạn xác nhận: " + r.overdue}
                  </p>
                </div>
                <span>
                  Xác nhận {r.confirmed}/{r.details}{" "}
                  {r.confirmed > 0 && " · " + seconds(r.confirmedSeconds)}
                </span>
                <button className="text-button" onClick={() => open(r.id)}>
                  Chi tiết
                </button>
              </div>
            ))
          )}
          <div className="ws-tools">
            {!!pages.length && (
              <button
                className="text-button"
                onClick={() => page(pages.slice(0, -1))}
              >
                Trang trước
              </button>
            )}
            {data.nextBeforeId && (
              <button
                className="text-button"
                onClick={() => page([...pages, data.nextBeforeId!])}
              >
                Trang sau
              </button>
            )}
          </div>
        </>
      )}
      {id === 0 ? (
        <Editor ctx={ctx} />
      ) : (
        id !== undefined && <Detail id={id} ctx={ctx} write={write} />
      )}
    </section>
  );
}
const clock = (s: string | null) => (s ? s.slice(0, 5) : "—");
const instant = (s: string | null) => (s ? timestamp(s) : "—");
function Detail({
  id,
  ctx,
  write,
  beginCancel = false,
}: {
  id: number;
  ctx: Context;
  write: boolean;
  beginCancel?: boolean;
}) {
  const { account } = useAuth();
  const { data: r, state } = useData<Order>(ctx.url + "/" + id);
  const [mode, set] = useState(beginCancel ? "cancel" : "");
  if (r && !ctx.management && mode === "edit" && write && r.status === "DRAFT")
    return <PersonalRequestEditor ctx={{ ...ctx, close: () => set("") }} order={r} />;
  if (r && !ctx.management && mode === "cancel" && r.canCancel) return (
    <Command title="Hủy đơn tăng ca" submitLabel="Xác nhận hủy đơn" cancelLabel="Quay lại"
      close={beginCancel ? ctx.close : () => set("")} done={ctx.done}
      submit={async (_,requestKey,reason) => {
        await post(ctx.url + "/" + r.id + "/actions", { requestKey, expectedVersion:r.version, reason, operation:"CANCEL" });
        return "Đã hủy đơn " + r.requestCode + ".";
      }}>
      <p><strong>{r.requestCode}</strong> · {r.details.length} khoảng giờ</p>
      <p>Thao tác hủy áp dụng cho toàn bộ đơn. Lịch sử xử lý vẫn được lưu.</p>
    </Command>
  );
  if (r && mode === "edit" && ctx.management) return <Editor ctx={ctx} order={r} />;
  if (r && mode === "send" && write && r.status === "DRAFT") return <Send ctx={ctx} order={r} />;
  if (!ctx.management) return (
    <Modal title="Chi tiết đơn tăng ca" containerClassName="personal-ot-dialog" onClose={ctx.close}>
      <div className="personal-ot-detail">
        {state}
        {r && <>
          <PersonalRequestContent order={r} url={ctx.url} employeeName={account?.fullName} />
          <div className="ws-tools personal-ot-footer">
            <Actions ctx={ctx} r={r} />
            {r.canCancel && <button type="button" className="button button-secondary" onClick={() => set("cancel")}>Hủy đơn</button>}
            {write && r.status === "DRAFT" && <>
              <button type="button" className="button button-secondary" onClick={() => set("edit")}>Sửa nháp</button>
              <button type="button" className="button button-primary" onClick={() => set("send")}>Gửi duyệt</button>
            </>}
            <button type="button" className="button button-secondary" data-cancel onClick={ctx.close}>Quay lại</button>
          </div>
          {mode === "cancel" && !r.canCancel && <Alert type="warning">Đơn hiện không đủ điều kiện hủy.</Alert>}
        </>}
      </div>
    </Modal>
  );
  return (
    <Modal
      title={"Đơn tăng ca #" + id + " · Nhân viên #" + ctx.employee}
      onClose={ctx.close}
    >
      {state}
      {r && (
        <div className="am-detail">
          <strong>
            {states[r.status]} · Đề nghị {types[r.originalType]}
          </strong>
          <p>{r.reason}</p>
          {r.decisionReason && <p>Quyết định · {r.decisionReason}</p>}
          {r.details.some((d) => d.confirmationId) && (
            <Benefits ctx={ctx} r={r} />
          )}
          <History ctx={ctx} r={r} />
          <Actions ctx={ctx} r={r} />
          {r.details.map((d) => (
            <div className="ot-line" key={d.id}>
              <strong>
                {date(d.workDate)} · {types[d.effectiveType ?? r.originalType]}
              </strong>
              <span>
                Đề nghị · {clock(d.requestedStart)} – {clock(d.requestedEnd)}
              </span>
              <span>
                Đã duyệt · {clock(d.approvedStart)} – {clock(d.approvedEnd)}
              </span>
              <span>
                Theo chấm công · {instant(d.calculatedStart)} –{" "}
                {instant(d.calculatedEnd)}
              </span>
              <span>
                Xác nhận · {instant(d.confirmedStart)} –{" "}
                {instant(d.confirmedEnd)}{" "}
                {d.confirmedSeconds != null && seconds(d.confirmedSeconds)}
              </span>
              <Actual ctx={ctx} r={r} d={d} />
              {d.deadline && (
                <small>Hạn xác nhận · {instant(d.deadline)}</small>
              )}
            </div>
          ))}
          {write &&
            (!ctx.management || account?.accountId === r.requesterId) &&
            r.status === "DRAFT" && (
              <div className="ws-tools">
                <button
                  className="button button-secondary"
                  onClick={() => set("edit")}
                >
                  Sửa nháp
                </button>
                <button
                  className="button button-primary"
                  onClick={() => set("send")}
                >
                  Gửi duyệt
                </button>
              </div>
            )}
        </div>
      )}
    </Modal>
  );
}
