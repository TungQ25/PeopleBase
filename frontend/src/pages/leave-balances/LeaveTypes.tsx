import { useRef, useState } from "react";
import { ApiRequestError, request } from "../../api/client";
import { Alert, EmptyState, Modal, StatusBadge, TableScroll } from "../../components/Common";
import { vi } from "../../locale/vi";
import { field } from "../attendance/field";
import { message, useData } from "../my-attendance/data";
import { policies, type Policy, type Props } from "./Policies";

const typesUrl = "/api/leave/types";
const statuses = { ACTIVE: vi.common.active, INACTIVE: vi.common.inactive };
const policyNames: Record<string, string> = {
  ANNUAL_LEAVE: "Phép năm",
  COMPENSATORY_LEAVE: "Nghỉ bù",
  UNPAID_LEAVE: "Không áp dụng",
};
const units = { DAY: "Ngày", MINUTE: "Phút" };
const fieldLabels: Record<string, string> = {
  name: "Tên loại nghỉ",
  description: "Mô tả",
  status: "Trạng thái",
  reason: "Lý do",
};

type LeaveType = {
  code: string;
  name: string;
  description: string | null;
  balanceTracking: boolean;
  balanceUnit: keyof typeof units | null;
  status: keyof typeof statuses;
};

function searchText(value: string) {
  return value.toLowerCase().normalize("NFD").replace(/\p{Mark}/gu, "").replace(/đ/g, "d");
}

export function LeaveTypes({ revision, done }: Props) {
  const catalog = useData<LeaveType[]>(typesUrl, revision);
  const policyCatalog = useData<Policy[]>(policies, revision);
  const [item, edit] = useState<LeaveType>();
  const [query, search] = useState("");
  const [status, filter] = useState("");
  const term = searchText(query.trim());
  const visible = catalog.data?.filter((type) =>
    (!status || status === type.status) &&
    (searchText(type.code).includes(term) || searchText(type.name).includes(term)),
  );
  const summary = [
    { label: "Loại nghỉ", value: catalog.data?.length },
    { label: "Chính sách phép năm", value: policyCatalog.data && new Set(policyCatalog.data.map((policy) => policy.code)).size },
    { label: "Nhân viên đã phân công", unavailable: true },
    { label: "Vấn đề về số dư", unavailable: true },
  ];

  return (
    <section className="leave-types" aria-label="Danh mục loại nghỉ">
      <div className="summary-grid leave-type-summary" role="group" aria-label="Tổng hợp danh mục">
        {summary.map(({ label, value, unavailable }) => (
          <div key={label}>
            {label}
            <strong>{value ?? "—"}</strong>
            {unavailable && <small>Chưa có số liệu tổng hợp</small>}
          </div>
        ))}
      </div>
      <div className="leave-type-filters">
        <label>
          Tìm kiếm
          <input type="search" placeholder="Tên hoặc mã loại nghỉ" value={query} onChange={(event) => search(event.target.value)} />
        </label>
        <label>
          Trạng thái
          <select value={status} onChange={(event) => filter(event.target.value)}>
            <option value="">Tất cả trạng thái</option>
            {Object.entries(statuses).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
      </div>
      {catalog.state}
      {policyCatalog.state}
      {visible && (visible.length ? (
        <TableScroll className="leave-type-table" label="Danh sách loại nghỉ">
          <table>
            <thead>
              <tr>
                <th scope="col">Mã</th>
                <th scope="col">Tên loại nghỉ</th>
                <th scope="col">Số dư</th>
                <th scope="col">Đơn vị</th>
                <th scope="col">Chính sách</th>
                <th scope="col">Trạng thái / Thao tác</th>
              </tr>
            </thead>
            <tbody>
              {visible.map((type) => (
                <tr key={type.code}>
                  <td>{type.code}</td>
                  <td>{type.name}</td>
                  <td>{type.balanceTracking ? "Có theo dõi" : "Không theo dõi"}</td>
                  <td>{type.balanceUnit ? units[type.balanceUnit] : "—"}</td>
                  <td>{policyNames[type.code] ?? "—"}</td>
                  <td>
                    <div className="leave-type-actions">
                      <StatusBadge value={type.status} />
                      <button type="button" className="text-button" aria-label={`Chỉnh sửa ${type.name}`} onClick={() => edit(type)}>
                        Chỉnh sửa
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </TableScroll>
      ) : (
        <EmptyState
          title={catalog.data?.length ? "Không có loại nghỉ phù hợp" : "Chưa có loại nghỉ"}
          description={catalog.data?.length ? "Thử đổi từ khóa hoặc trạng thái." : "Danh mục hiện chưa có dữ liệu."}
        />
      ))}
      <Alert type="info">
        Danh mục gồm ba loại nghỉ. Chỉ loại nghỉ đang sử dụng mới được dùng cho yêu cầu mới.
      </Alert>
      {item && <LeaveTypeEditor item={item} close={() => edit(undefined)} done={done} />}
    </section>
  );
}

function LeaveTypeEditor({ item, close, done }: {
  item: LeaveType;
  close: () => void;
  done: Props["done"];
}) {
  const [status, setStatus] = useState(item.status);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const saving = useRef(false);

  return (
    <Modal title="Chỉnh sửa loại nghỉ" containerClassName="leave-type-editor" onClose={() => {
      if (!saving.current) close();
    }}>
      <form className="modal-form" aria-busy={busy} onSubmit={async (event) => {
        event.preventDefault();
        if (saving.current) return;
        const form = new FormData(event.currentTarget);
        const name = field(form, "name");
        const reason = field(form, "reason");
        if (!name || !reason) {
          setError(!name ? "Vui lòng nhập tên loại nghỉ." : "Vui lòng nhập lý do thay đổi.");
          return;
        }
        saving.current = true;
        setBusy(true);
        setError("");
        try {
          const saved = await request<LeaveType>(typesUrl + "/" + encodeURIComponent(item.code), {
            method: "PUT",
            body: JSON.stringify({ name, description: field(form, "description") || null, status, reason }),
          });
          close();
          done("Đã lưu loại nghỉ " + saved.name + ".");
        } catch (failure) {
          const details = failure instanceof ApiRequestError
            ? Object.entries(failure.fieldMessages).map(([key, value]) => `${fieldLabels[key] ?? key} – ${value}`)
            : [];
          setError(details.join(" ") || message(failure));
        } finally {
          saving.current = false;
          setBusy(false);
        }
      }}>
        <label>
          Mã
          <input value={item.code} readOnly />
        </label>
        <label>
          Tên loại nghỉ
          <input name="name" maxLength={150} defaultValue={item.name} required disabled={busy} />
        </label>
        <label>
          Mô tả
          <textarea name="description" rows={2} maxLength={2000} defaultValue={item.description ?? ""} disabled={busy} />
        </label>
        <label>
          Theo dõi số dư
          <input value={item.balanceUnit ? `Có · ${units[item.balanceUnit]}` : "Không theo dõi"} readOnly />
        </label>
        <label>
          Trạng thái
          <select value={status} disabled={busy} onChange={(event) => setStatus(event.target.value as LeaveType["status"])}>
            {Object.entries(statuses).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
        {status === "INACTIVE" && item.status === "ACTIVE" && (
          <Alert type="warning">
            Ngừng sử dụng sẽ chặn yêu cầu mới và giữ lịch sử hiện có.
            {item.code === "ANNUAL_LEAVE" && " Cần kết thúc các chính sách phép năm đang hoặc sẽ có hiệu lực trước."}
          </Alert>
        )}
        <label>
          Lý do thay đổi
          <textarea name="reason" rows={2} maxLength={2000} required disabled={busy} />
        </label>
        {error && <Alert>{error}</Alert>}
        <footer>
          <button data-cancel type="button" className="button button-secondary" disabled={busy} onClick={close}>Hủy</button>
          <button type="submit" className="button button-primary" disabled={busy}>{busy ? "Đang lưu…" : "Lưu loại nghỉ"}</button>
        </footer>
      </form>
    </Modal>
  );
}
