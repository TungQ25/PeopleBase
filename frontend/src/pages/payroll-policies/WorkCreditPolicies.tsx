import { useState } from "react";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { organizationScope } from "../../routes/permissions";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post, useData } from "../my-attendance/data";
import { Meals } from "./Meals";
import { root } from "./model";
import { range, span, type Period } from "./period";
import { Dates, Decision, Filter } from "./shared";

type Policy = Period & { id: number; versionNo: number; decisionAssetId: number; approvedById: number; approvedAt: string };
const url = root + "work-credit-policies";
const lateRule = "Dùng phút công thực tế đã chốt sau khi loại thời gian đi muộn/về sớm. Không trừ lần hai.";
const incompleteRule = "Cần chứng cứ và quyết định quy đổi đúng phiên bản công, tối đa bằng phút lịch.";
const rules = [
  ["Có mặt · Đủ dữ liệu", "Tính phút làm việc thông thường hợp lệ, làm tròn xuống theo ca, tối đa bằng phút lịch."],
  ["Đi muộn / Về sớm", lateRule],
  ["Thiếu dữ liệu chưa xử lý", "Chặn xem thử cho đến khi nguồn công được xử lý."],
  ["Thiếu dữ liệu đã chấp nhận", incompleteRule],
  ["Vắng mặt", "Tính 0 phút cho phần nghỉ không có nguồn bao phủ hợp lệ."],
  ["Nghỉ phép năm đã duyệt", "Tính phút lịch đủ điều kiện, không chồng với nguồn công khác."],
  ["Nghỉ bù đã duyệt", "Tính phút lịch nếu có giao dịch giữ chỗ và sử dụng nghỉ bù hợp lệ. Không trả OT từ cùng nguồn đã bù."],
  ["Nghỉ không lương đã duyệt", "Loại khỏi phút tính lương. Không khấu trừ thêm cho cùng khoảng nghỉ."],
  ["Ngày lễ có ca theo lịch", "Tính phút lịch đủ điều kiện và giữ nhất quán với phút công chuẩn."],
  ["Tạm ngừng làm việc", "Chặn khi cần chính sách áp dụng riêng cho quyền lợi trong thời gian tạm ngừng."],
  ["Không có ca theo lịch", "Không tính phút công thông thường. OT xác nhận dùng nguồn riêng."],
  ["Nguồn nghỉ và công xung đột", "Chặn cho đến khi nguồn được đối soát và xử lý."],
  ["Chấm công ngoài lịch", "Không tự cộng phút công thông thường."],
];

export function WorkCreditPolicies() {
  const { can } = useAuth();
  const [on, filter] = useState("");
  const [active, select] = useState<number>();
  const [revision, refresh] = useState(0);
  const [expected, edit] = useState<number>();
  const [notice, show] = useState("");
  const { data, state } = useData<Policy[]>(url, revision);
  const rows = data?.filter((row) => !on || (row.effectiveFrom <= on && (!row.effectiveTo || on < row.effectiveTo))) ?? [];
  const policy = rows.find((row) => row.id === active) ?? rows[0];
  const editable = can("payroll.manage_work_credit_policy", organizationScope);
  return <section className="pp-catalog pp-work-policy" aria-label="Chính sách quy đổi công">
    <h2>Chính sách quy đổi công</h2>
    <Filter key={revision} onChange={filter} />
    {state}
    {notice && <Alert type="success" onClose={() => show("")}>{notice}</Alert>}
    {data && (policy ? <dl className="panel pp-catalog-facts">
      <div><dt>Phiên bản / Hiệu lực</dt><dd><select aria-label="Phiên bản quy đổi công" value={policy.id}
        onChange={(event) => select(Number(event.target.value))}>
        {rows.map((row) => <option key={row.id} value={row.id}>Phiên {row.versionNo} · #{row.id}</option>)}
        </select><small>{span(policy)}</small>
        <small>Quyết định #{policy.decisionAssetId} · Tài khoản #{policy.approvedById} · {timestamp(policy.approvedAt)}</small></dd></div>
      <div><dt>Bộ quy tắc</dt><dd>Theo quy tắc chuẩn</dd></div>
      <div><dt>Đơn vị</dt><dd>Phút</dd></div>
      <div><dt>Nguồn lịch</dt><dd>Theo phiên bản có hiệu lực</dd></div>
    </dl> : <EmptyState title="Không có phiên bản phù hợp" description="Tra cứu ngày khác hoặc xem tất cả phiên bản." />)}
    <div className="panel">
      <TableScroll label="Quy tắc quy đổi phút công">
        <table className="pp-work-rules">
          <thead><tr><th scope="col">Nguồn / Kết quả</th><th scope="col">Phút tính lương / Điều kiện chặn</th></tr></thead>
          <tbody>{rules.map(([source, rule]) => <tr key={source}><th scope="row">{source}</th><td>{rule}</td></tr>)}</tbody>
        </table>
      </TableScroll>
    </div>
    <Alert type="info"><strong>Phút công chuẩn toàn kỳ</strong><br />
      Dùng lịch lý thuyết theo phiên bản hiệu lực, gồm cả ngày trước khi vào làm và sau ngày làm việc cuối cùng.
      Các ngày ngoài thời gian làm việc chỉ dùng cho mẫu số. Phút tính lương không vượt phút lịch của ca.
    </Alert>
    {data && editable && <div className="ws-tools">
      <button type="button" className="button button-primary" onClick={() => edit(Math.max(0, ...data.map((row) => row.versionNo)))}>
        Đăng ký phiên bản
      </button>
      <button type="button" className="text-button" onClick={() => {
        filter("");
        refresh((number) => number + 1);
      }}>Tải lại phiên bản</button>
    </div>}
    {policy && <div><Meals key={policy.id} id={policy.id} /></div>}
    {expected !== undefined && <Command title="Phiên bản chính sách quy đổi công" close={() => edit(undefined)}
      containerClassName="pp-catalog-dialog pp-assignment-dialog" submitLabel="Lưu phiên bản" cancelLabel="Đóng"
      submit={async (form, _, reason) => {
        const saved = await post<Policy>(url, {
          expectedLastVersion: expected, ...range(form), decisionAssetId: Number(field(form, "asset")), reason,
        });
        select(saved.id);
        return "Đã đăng ký phiên " + saved.versionNo + " · " + span(saved);
      }}
      done={(message) => { show(message); filter(""); refresh((number) => number + 1); }}>
      <label>Phiên bản mới<input readOnly value={expected + 1} /></label>
      <div>
        <Dates />
        <small className="pp-note">Ngày bắt đầu từ ngày nghiệp vụ hiện tại. Ngày kết thúc, nếu có, là mốc loại trừ.</small>
      </div>
      <dl className="pp-box pp-preview-facts">
        <div><dt>Đi muộn / Về sớm</dt><dd>{lateRule}</dd></div>
        <div><dt>Thiếu dữ liệu đã chấp nhận</dt><dd>{incompleteRule}</dd></div>
        <div><dt>Ngày lễ / Nghỉ hưởng lương / Quyền lợi</dt><dd>Dùng phút lịch đủ điều kiện. Tạm ngừng làm việc cần chính sách riêng.</dd></div>
      </dl>
      <Alert type="info">Các quy tắc trên do hệ thống áp dụng. Phiên bản mới ghi hiệu lực và chứng từ quyết định, giữ lịch sử các phiên bản trước.</Alert>
      <Decision />
    </Command>}
  </section>;
}
