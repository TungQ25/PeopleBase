import { useState } from "react";
import { Alert, EmptyState, Pagination, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import type { EmployeeDirectory } from "../../types";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { useData, post } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { EmployeePicker } from "../schedules/EmployeePicker";
import { employeeLabel } from "./assignmentData";
import { compUrl, compPolicyLabel, compDuration, compHours, number, type CompRoster, type OtSource, type Policies, type Workspace } from "./compensatoryData";
import { Ledger } from "./Ledger";
import type { Props } from "./Policies";

export function Compensatory({ revision, done, initialEmployee, initialConfirmation }: Props & {
  initialEmployee?: number; initialConfirmation?: number;
}) {
  const [tab, view] = useState<"balances" | "policies">("balances");
  const [selected, open] = useState(initialEmployee);
  const [fromOvertime, setFromOvertime] = useState(initialConfirmation);
  return (
    <section className="leave-compensatory" aria-label="Quỹ nghỉ bù">
      <nav className="page-tabs page-tabs-filled" aria-label="Nghiệp vụ nghỉ bù">
        <button type="button" aria-current={tab === "balances" ? "page" : undefined} onClick={() => view("balances")}>Sổ nghỉ bù</button>
        <button type="button" aria-current={tab === "policies" ? "page" : undefined} onClick={() => view("policies")}>Chính sách nghỉ bù</button>
      </nav>
      {tab === "policies" ? <CompPolicies /> : selected ? (
        <CompAccount key={selected} id={selected} revision={revision} done={done}
          initialConfirmation={fromOvertime} back={() => { open(undefined); setFromOvertime(undefined); }} />
      ) : <CompDirectory revision={revision} open={(id) => { open(id); window.scrollTo(0, 0); }} />}
    </section>
  );
}

const dayContext: Record<string, string> = {
  NORMAL_WORKING_DAY: "Ngày làm việc bình thường",
  SCHEDULED_DAY_OFF: "Ngày nghỉ theo lịch",
  HOLIDAY: "Ngày lễ",
};

function CompPolicies() {
  const { data, state } = useData<Policies>("/api/leave/compensatory-policies");
  return (
    <section className="panel annual-section" aria-label="Chính sách nghỉ bù đã lưu">
      <h2>Chính sách nghỉ bù</h2>
      {state}
      {data && (data.items.length ? (
        <TableScroll label="Phiên bản chính sách nghỉ bù">
          <table>
            <thead><tr><th scope="col">Chính sách</th><th scope="col">Bối cảnh ngày OT</th>
              <th scope="col">Phút nghỉ bù / phút OT</th><th scope="col">Hiệu lực</th><th scope="col">Trạng thái</th></tr></thead>
            <tbody>{data.items.map(({ reference, dayContext: context, rate, effectiveFrom, effectiveTo }) => (
              <tr key={reference.id}>
                <td>{compPolicyLabel(reference)}</td><td>{dayContext[context] ?? context}</td><td>{number.format(rate)}</td>
                <td>Từ {date(effectiveFrom)}{effectiveTo && <small>Đến trước {date(effectiveTo)}</small>}</td>
                <td>{effectiveTo && effectiveTo <= data.businessDate ? "Đã kết thúc"
                  : effectiveFrom > data.businessDate ? "Chờ hiệu lực" : "Đang hiệu lực"}</td>
              </tr>
            ))}</tbody>
          </table>
        </TableScroll>
      ) : <EmptyState title="Chưa có chính sách nghỉ bù" description="Tra cứu lại khi đã có phiên chính sách được phê duyệt." />)}
      <dl className="annual-preview">
        <div><dt>Một ngày chuẩn 8 giờ</dt><dd>480 phút</dd></div>
        <div><dt>Nửa ngày tham chiếu</dt><dd>240 phút</dd></div>
      </dl>
      <Alert type="info">Khi đăng ký nghỉ, hệ thống trừ theo thời lượng ca thực tế và giữ lại phần phút lẻ. Quỹ nghỉ bù được ghi liên tục qua các năm.</Alert>
    </section>
  );
}

function CompDirectory({ revision, open }: { revision: number; open: (id: number) => void }) {
  const { can } = useAuth();
  const directory = can("employee.view");
  const credit = can("leave.credit_compensatory", ["ORGANIZATION"]);
  const [showPicker, show] = useState(false);
  const [filters, apply] = useState(new URLSearchParams());
  const [page, turn] = useState(0);
  const query = new URLSearchParams(filters);
  query.set("page", String(page));
  const roster = useData<CompRoster>(directory ? "/api/leave/compensatory-balances?" + query : null, revision);
  const people = useData<Pick<EmployeeDirectory,"units">>(directory ? "/api/employees?size=1" : null);
  const departments = new Map(people.data?.units.map((unit) => [unit.departmentId,unit.departmentName]));
  return (
    <>
      {directory && (
        <form className="leave-assignment-filters comp-filters" onReset={() => { apply(new URLSearchParams()); turn(0); }}
          onSubmit={(event) => {
            event.preventDefault();
            const next = new URLSearchParams();
            for (const [name, value] of new FormData(event.currentTarget)) {
              if (String(value).trim()) next.set(name,String(value).trim());
            }
            apply(next);
            turn(0);
          }}>
          <label>Tìm kiếm<input type="search" name="search" maxLength={150} placeholder="Tên hoặc mã nhân viên" /></label>
          <label>Phòng ban hiện tại<select name="departmentId" aria-label="Phòng ban hiện tại">
            <option value="">Tất cả trong phạm vi</option>
            {[...departments].map(([id,name]) => <option key={id} value={id}>{name}</option>)}
          </select></label>
          <div className="leave-assignment-filter-actions">
            <button className="button button-secondary">Áp dụng bộ lọc</button>
            <button type="reset" className="text-button">Xóa bộ lọc</button>
          </div>
        </form>
      )}
      {people.state}
      {directory && credit && (
        <div><button type="button" className="button button-primary" aria-expanded={showPicker} onClick={() => show(!showPicker)}>
          {showPicker ? "Đóng tra cứu nguồn OT" : "Ghi nhận từ nguồn OT"}
        </button></div>
      )}
      {(!directory || showPicker) && (
        <EmployeePicker>{(id) => <button type="button" className="button button-secondary" onClick={() => open(id)}>Mở sổ nghỉ bù</button>}</EmployeePicker>
      )}
      {roster.state}
      {roster.data && (roster.data.items.length ? (
        <TableScroll label="Số dư nghỉ bù đã ghi">
          <table>
            <thead><tr>{["Nhân viên","Khả dụng","Đang giữ chỗ","Đã dùng","Thao tác"].map((value) => <th key={value} scope="col">{value}</th>)}</tr></thead>
            <tbody>{roster.data.items.map(({ employee, balance }) => (
              <tr key={employee.id}>
                <td>{employee.name}<small>{employee.code}</small></td>
                <td><strong>{compDuration(balance.availableSeconds)}</strong></td>
                <td>{compDuration(balance.pendingSeconds)}</td><td>{compDuration(balance.usedSeconds)}</td>
                <td><button type="button" className="text-button" aria-label={"Xem sổ " + employeeLabel(employee)}
                  onClick={() => open(employee.id)}>Xem sổ</button></td>
              </tr>
            ))}</tbody>
          </table>
        </TableScroll>
      ) : <EmptyState title="Chưa có quỹ nghỉ bù phù hợp" description="Sổ xuất hiện sau khi ghi nhận thành công nguồn OT hợp lệ đầu tiên." />)}
      {roster.data && (page > 0 || roster.data.total > roster.data.size) && (
        <Pagination label="Phân trang sổ nghỉ bù" onPrevious={page > 0 ? () => turn(page-1) : undefined}
          onNext={(page+1)*roster.data.size < roster.data.total ? () => turn(page+1) : undefined}>
          Trang {page+1} / {Math.max(1,Math.ceil(roster.data.total/roster.data.size))}
        </Pagination>
      )}
    </>
  );
}

function CompAccount({ id, revision, done, back, initialConfirmation }: Props & {
  id: number; back: () => void; initialConfirmation?: number;
}) {
  const { can, account } = useAuth();
  const url = compUrl(id);
  const { data, state } = useData<Workspace>(url + "/workspace",revision);
  const [selectSource, showSources] = useState(initialConfirmation != null);
  const [selection, select] = useState(initialConfirmation == null ? "" : String(initialConfirmation));
  const sources = useData<OtSource[]>(selectSource && data ? url + "/ot-sources" : null,revision);
  const selected = sources.data?.find((row) => String(row.confirmationId) === selection);
  const writable = Boolean(selected && (selected.canCredit || selected.canReconcile));
  const active = data?.history.find((row) => row.policy);
  const canAdjust = can("leave.adjust_compensatory",["ORGANIZATION"]) && account?.employeeId !== id;
  return (
    <>
      <div><button type="button" className="text-button" onClick={back}>Về danh sách sổ nghỉ bù</button></div>
      {state}
      {data && (
        <>
          <section className="panel annual-section" aria-label="Chi tiết sổ nghỉ bù">
            <h2>{employeeLabel(data.employee)}</h2>
            {data.balance ? (
              <>
                <div className="summary-grid" role="group" aria-label="Số dư nghỉ bù">
                  <div>Phút khả dụng<strong>{compDuration(data.balance.availableSeconds)}</strong></div>
                  <div>Giờ khả dụng<strong>{compHours(data.balance.availableSeconds)}</strong></div>
                  <div>Đang giữ chỗ<strong>{compDuration(data.balance.pendingSeconds)}</strong></div>
                  <div>Đã dùng<strong>{compDuration(data.balance.usedSeconds)}</strong></div>
                </div>
                <dl className="annual-preview">
                  <div><dt>Chính sách tại nguồn gần nhất</dt><dd>{compPolicyLabel(active?.policy ?? null)}</dd></div>
                  <div><dt>Nguồn gần nhất</dt><dd>{active?.confirmationId ? "Xác nhận OT #" + active.confirmationId : "—"}</dd></div>
                </dl>
              </>
            ) : <p>Chưa có quỹ nghỉ bù. Lần ghi nhận OT hợp lệ đầu tiên sẽ mở sổ.</p>}
          </section>
          <div><button type="button" className="button button-primary" onClick={() => { select(""); showSources(true); }}>
            Kiểm tra nguồn OT
          </button></div>
          <Ledger id={id} revision={revision} done={done} url={url} timezone={data.timezone} history={data.history} canAdjust={canAdjust} />
          {selectSource && (
            <Command title="Xác nhận nguồn nghỉ bù" containerClassName="leave-policy-dialog"
              close={() => showSources(false)} done={done} cancelLabel="Hủy"
              submitLabel={selected?.canReconcile && !selected.canCredit ? "Đối soát chênh lệch" : "Ghi nhận nghỉ bù"}
              submitDisabled={!writable} hideReason={!writable}
              submit={async (form, requestKey, reason) => {
                if (!selected || !writable) throw new Error("Chọn nguồn OT còn đủ điều kiện.");
                const body = { requestKey, reason, evidenceAssetId: Number(field(form,"asset")), confirmationId: selected.confirmationId };
                if (selected.canCredit) {
                  const result = await post<{ creditedSeconds: number; entryNo: number }>(url + "/credits",body);
                  return "Đã ghi " + compDuration(result.creditedSeconds) + " · Giao dịch #" + result.entryNo + ".";
                }
                const result = await post<{ deltaSeconds: number }>(url + "/reconciliations",{
                  ...body, expectedNetSeconds: selected.netSeconds, deltaSeconds: selected.deltaSeconds,
                });
                return "Đã đối soát " + compDuration(result.deltaSeconds) + ".";
              }}>
              <p>{employeeLabel(data.employee)}</p>
              {sources.state}
              {sources.data?.length === 0 && <Alert type="info">Chưa có nguồn OT đã xác nhận đủ điều kiện tra cứu.</Alert>}
              {selection && !!sources.data?.length && !selected && <Alert type="warning">Phiên từ liên kết đã đổi hoặc ngoài phạm vi truy cập. Chọn nguồn hiện hành để tra cứu.</Alert>}
              {!!sources.data?.length && (
                <label>Nguồn OT<select aria-label="Nguồn OT" value={selection} onChange={(event) => select(event.target.value)}>
                  <option value="">Chọn xác nhận OT</option>
                  {sources.data.map((row) => <option key={row.confirmationId} value={row.confirmationId}>
                    {date(row.workDate)} · Xác nhận #{row.confirmationId} · Phiên {row.versionNo}
                  </option>)}
                </select></label>
              )}
              {selected && (
                <>
                  <dl className="annual-preview">
                    <div><dt>Loại quỹ</dt><dd>Nghỉ bù</dd></div>
                    <div><dt>Chính sách tại nguồn</dt><dd>{compPolicyLabel(selected.policy)}</dd></div>
                    <div><dt>OT đã xác nhận</dt><dd>{selected.confirmedSeconds === null ? "—" : compDuration(selected.confirmedSeconds)}</dd></div>
                    <div><dt>Thời điểm xác nhận</dt><dd>{timestamp(selected.confirmedAt,data.timezone)}</dd></div>
                    <div><dt>Tỷ lệ phút nghỉ bù / phút OT</dt><dd>{selected.rate === null ? "—" : number.format(selected.rate)}</dd></div>
                    <div><dt>Theo nguồn</dt><dd>{compDuration(Number(selected.expectedSeconds))}</dd></div>
                    <div><dt>Đã ghi</dt><dd>{compDuration(Number(selected.netSeconds))}</dd></div>
                    <div><dt>Chênh lệch</dt><dd>{compDuration(Number(selected.deltaSeconds))}</dd></div>
                  </dl>
                  {writable ? (
                    <label>ID chứng từ đã lưu<input type="number" name="asset" min="1" max={Number.MAX_SAFE_INTEGER} step="1" required /></label>
                  ) : <Alert type="info">{Number(selected.deltaSeconds) === 0 ? "Nguồn OT đã khớp sổ." : "Nguồn OT hiện chỉ có thể tra cứu."}</Alert>}
                </>
              )}
            </Command>
          )}
        </>
      )}
    </>
  );
}
