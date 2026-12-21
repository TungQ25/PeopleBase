import { useState, useRef } from "react";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { useData, post } from "../my-attendance/data";
import { request } from "../../api/client";
import { DateTimeField } from "../../components/DateTimeField";
import { timestamp } from "../../utils/localDateTime";
import { useAuth } from "../../context/AuthContext";
import { organizationScope } from "../../routes/permissions";
import { span, type Period as Range } from "../payroll-policies/period";
import { date } from "../my-attendance/format";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { url, calendarMonth, checkMonth, labels, policyCoversMonth, type Context } from "./model";
type Policy = Range & { id: number; planCode: string; versionNo: number; currency: string };
export function Create({
  close,
  done,
}: {
  close: () => void;
  done: (s: string, n: number) => void;
}) {
  const { data, state } = useData<Policy[]>("/api/payroll/policies");
  const [month, chooseMonth] = useState("");
  const [policy, choosePolicy] = useState("");
  const range = calendarMonth(month);
  const available = range ? data?.filter((item) => policyCoversMonth(item, range)) : undefined;
  const selected = available?.find((item) => String(item.id) === policy);
  const created = useRef(0);
  return (
    <Command
      title="Tạo kỳ lương"
      containerClassName="pr-period-dialog"
      cancelLabel="Đóng"
      submitLabel="Tạo kỳ lương"
      submitDisabled={!selected}
      clearErrorOnEdit
      close={close}
      done={(s) => done(s, created.current)}
      submit={async (f, _, reason) => {
        const month = field(f, "month"),
          payoutTargetDate = field(f, "payout"),
          code = field(f, "code"),
          policyId = Number(field(f, "policy"));
        const policy = data?.find((p) => p.id === policyId);
        if (!policy || !code)
          throw Error("Nhập mã kỳ và chọn chính sách lương.");
        checkMonth(month, payoutTargetDate, policy);
        const r = await post<{ id: number }>(url, {
          month,
          payoutTargetDate,
          policyId,
          code,
          reason,
        });
        created.current = r.id;
        return "Đã tạo kỳ " + code + " #" + r.id;
      }}
    >
      <label>
        Tháng lương
        <DateTimeField name="month" kind="month" onValue={(value) => { chooseMonth(value); choosePolicy(""); }} required />
      </label>
      <label>Khoảng kỳ lương
        <input readOnly value={range ? date(range.start) + " – " + date(range.end) : ""} placeholder="Tự xác định theo tháng dương lịch" />
      </label>
      {state}
      <label>
        Kế hoạch / phiên chính sách lương
        <select required name="policy" value={policy} disabled={!available?.length} onChange={(event) => choosePolicy(event.target.value)}>
          <option value="">Chọn chính sách</option>
          {available?.map((p) => (
            <option key={p.id} value={p.id}>
              {p.planCode} · Phiên {p.versionNo} · {span(p)}
            </option>
          ))}
        </select>
      </label>
      {available?.length === 0 && <Alert type="warning">Chưa có phiên chính sách lương bao phủ toàn bộ tháng.</Alert>}
      <label>
        Mã kỳ
        <input name="code" required maxLength={50} />
      </label>
      <label>
        Ngày trả dự kiến
        <DateTimeField name="payout" required />
      </label>
      <div className="pr-period-form-row">
        <label>Tiền tệ<input readOnly value={selected?.currency ?? "VND"} /></label>
        <label>Trạng thái khi tạo<input readOnly value={labels.OPEN} /></label>
      </div>
      <p className="pr-note">Ngày trả dự kiến từ ngày cuối tháng trở đi. Mỗi kế hoạch có một kỳ cho cùng tháng.</p>
    </Command>
  );
}
type Metadata = {
  revision: number;
  displayName: string;
  note: string | null;
  changedAt: string | null;
  changedById: number | null;
};
type Info = {
  metadata: Metadata;
  metadataEditable: boolean;
  policy: {
    currency: string;
    roundingRule: string;
  };
  workCreditPolicy: { id: number; versionNo: number };
  overtimeBasisPolicy: { id: number; versionNo: number };
};
const transitions = [
  { from: ["OPEN"], action: "Kiểm tra nguồn và khóa đầu vào", to: "INPUT_LOCKED", area: "Đầu vào" },
  { from: ["INPUT_LOCKED"], action: "Mở khóa đầu vào khi đủ điều kiện", to: "OPEN", area: "Đầu vào" },
  { from: ["INPUT_LOCKED"], action: "Tính chính thức từ bản chụp đang dùng", to: "CALCULATED", area: "Tính lương" },
  { from: ["CALCULATED"], action: "Gửi lần tính sang rà soát", to: "IN_REVIEW", area: "Tính lương" },
  { from: ["IN_REVIEW"], action: "Từ chối lần tính, giữ bản chụp đầu vào", to: "INPUT_LOCKED", area: "Tính lương" },
  { from: ["CALCULATED", "IN_REVIEW"], action: "Tính lại có thẩm quyền, lưu lần cũ và mở đầu vào", to: "OPEN", area: "Tính lương" },
  { from: ["IN_REVIEW"], action: "Duyệt đúng lần tính bằng thẩm quyền độc lập", to: "APPROVED", area: "Tính lương" },
  { from: ["APPROVED"], action: "Đối soát và đóng kỳ theo điều kiện tài chính", to: "CLOSED", area: "Tài chính" },
];
const eventLabels: Record<string, string> = { PAYROLL_CREATE_PERIOD: "Tạo kỳ lương", PAYROLL_MANAGE_PERIOD: "Cập nhật thông tin kỳ" };

export function Overview({ ctx, reviewInputs }: { ctx: Context; reviewInputs: () => void }) {
  const { can } = useAuth();
  const [edit, set] = useState(false);
  const { data, state } = useData<Info>(ctx.path);
  const { data: history, state: historyState } = useData<{
    events: { action: string; actorId: number | null; occurredAt: string; reason: string; revision: number | null }[];
    revisions: Metadata[];
  }>(ctx.path + "/history");
  return (
    <>
      {state}
      {data && (
        <>
          <dl className="pr-period-facts">
            <div><dt>Chính sách kỳ</dt><dd>#{ctx.period.policyId} · Phiên {ctx.period.policyVersionNo}</dd></div>
            <div><dt>Quy đổi công</dt><dd>#{data.workCreditPolicy.id} · Phiên {data.workCreditPolicy.versionNo}</dd></div>
            <div><dt>Căn cứ OT</dt><dd>#{data.overtimeBasisPolicy.id} · Phiên {data.overtimeBasisPolicy.versionNo}</dd></div>
            <div><dt>Tiền tệ / Làm tròn</dt><dd>{data.policy.currency} · {data.policy.roundingRule}</dd></div>
          </dl>
          {data.metadata.note && <p>Ghi chú kỳ: {data.metadata.note}</p>}
          {ctx.period.status === "OPEN" && data.metadataEditable &&
            can("payroll.manage_period", organizationScope) && (
              <div>
                <button
                  className="button button-secondary"
                  onClick={() => set(true)}
                >
                  Sửa thông tin kỳ
                </button>
              </div>
            )}
          {ctx.period.status === "OPEN" && !data.metadataEditable &&
            <Alert type="info">Kỳ đang mở và vẫn giữ bản chụp đã niêm phong. Thông tin kỳ được bảo toàn.</Alert>}
          {edit && (
            <Command
              title="Sửa thông tin kỳ"
              containerClassName="pr-period-dialog"
              cancelLabel="Đóng"
              submitLabel="Lưu thông tin"
              close={() => set(false)}
              done={ctx.done}
              submit={async (f, _, reason) => {
                await request(ctx.path + "/metadata", {
                  method: "PUT",
                  body: JSON.stringify({
                    displayName: field(f, "name"),
                    note: field(f, "note"),
                    expectedRevision: data.metadata.revision,
                    reason,
                  }),
                });
                return "Đã cập nhật thông tin kỳ.";
              }}
            >
              <label>
                Tên hiển thị
                <input
                  name="name"
                  defaultValue={data.metadata.displayName ?? ""}
                  required
                  maxLength={150}
                />
              </label>
              <label>
                Ghi chú
                <textarea
                  name="note"
                  maxLength={1000}
                  defaultValue={data.metadata.note ?? ""}
                />
              </label>
            </Command>
          )}
        </>
      )}
      <h3>Vòng đời kỳ lương</h3>
      <div className="panel pr-period-table">
        <TableScroll label="Các bước vòng đời kỳ lương">
          <table>
            <thead><tr><th scope="col">Từ trạng thái</th><th scope="col">Bước nghiệp vụ</th><th scope="col">Đến trạng thái</th></tr></thead>
            <tbody>{transitions.map((step) => <tr className={step.from.includes(ctx.period.status) ? "pr-transition-current" : undefined}
              key={step.action}>
              <th scope="row">{step.from.map((status) => labels[status]).join(" / ")}</th>
              <td>{step.action}<small>{step.area}</small></td>
              <td>{labels[step.to]}</td>
            </tr>)}</tbody>
          </table>
        </TableScroll>
      </div>
      <Alert type="info">Kỳ lương theo tháng dương lịch. Nguồn kỳ công được đối chiếu theo ngày và phiên đã chốt.
        Khóa đầu vào giữ bản chụp để tính lương. Đóng kỳ là bước tài chính sau duyệt.</Alert>
      {ctx.period.status === "CLOSED" && <Alert type="info">Kỳ đã đóng. Kết quả chi trả được tra riêng tại nguồn tài chính.</Alert>}
      {(ctx.period.status === "OPEN" || ctx.period.status === "INPUT_LOCKED") &&
        <div><button type="button" className="button button-secondary" onClick={reviewInputs}>Kiểm tra đầu vào</button></div>}
      <h3>Lịch sử thông tin kỳ</h3>
      {historyState}
      {history && (history.revisions.length || history.events.length ? <div className="panel pr-period-table">
        <TableScroll label="Lịch sử tạo và sửa thông tin kỳ">
          <table>
            <thead><tr><th scope="col">Thao tác</th><th scope="col">Thời điểm / Người thực hiện</th><th scope="col">Nội dung / Lý do</th></tr></thead>
            <tbody>{history.events.map((event, index) => {
              const revision = history.revisions.find((entry) => entry.revision === event.revision);
              return <tr key={event.occurredAt + index}>
                <th scope="row">{eventLabels[event.action] ?? event.action}{event.revision != null && <small>Phiên {event.revision}</small>}</th>
                <td>{timestamp(event.occurredAt)}{event.actorId != null && <small>Tài khoản #{event.actorId}</small>}</td>
                <td>{revision && <strong>{revision.displayName}</strong>}
                  {revision?.note && <small>{revision.note}</small>}<small>{event.reason}</small></td>
              </tr>;
            })}
            {history.revisions.filter((row) => !history.events.some((event) => event.revision === row.revision)).map((row) =>
              <tr key={"revision:" + row.revision}><th scope="row">Phiên {row.revision}</th>
                <td>{row.changedAt ? timestamp(row.changedAt) : "—"}{row.changedById != null && <small>Tài khoản #{row.changedById}</small>}</td>
                <td>{row.displayName}{row.note && <small>{row.note}</small>}</td></tr>)}</tbody>
          </table>
        </TableScroll>
      </div> : <EmptyState title="Chưa có sự kiện thông tin kỳ được ghi nhận" description="Thông tin hiện hành hiển thị ở đầu trang." />)}
    </>
  );
}
