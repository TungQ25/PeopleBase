import { useState } from "react";
import { ApiRequestError } from "../../api/client";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post, useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";

export type Props = { revision: number; done: (text: string) => void };
export type Policy = {
  id: number;
  name: string;
  revisionNo: number;
  code: string;
  monthlyAccrualDays: number;
  annualEntitlementDays: number;
  maxCarryForwardDays: number;
  effectiveFrom: string;
  effectiveTo: string | null;
};
type Workspace = {
  businessDate: string;
  annualLeaveActive: boolean;
  policies: Policy[];
};
type Action = { mode: "create"; previous?: Policy } | { mode: "close"; policy: Policy };
export const policies = "/api/leave/policies";
const annualOptions = [12, 18, 24];
const days = new Intl.NumberFormat("vi-VN");
const fieldLabels: Record<string, string> = {
  code: "Mã chính sách",
  name: "Tên chính sách",
  effectiveFrom: "Hiệu lực từ",
  effectiveTo: "Kết thúc hiệu lực vào",
  monthlyAccrualDays: "Tích lũy mỗi tháng",
  maxCarryForwardDays: "Giới hạn chuyển năm",
  reason: "Lý do",
};

export function Policies({ revision, done }: Props) {
  const { data, state } = useData<Workspace>(policies + "/workspace", revision);
  const [action, setAction] = useState<Action>();
  const latestByCode = new Map<string, number>();
  for (const policy of data?.policies ?? []) {
    latestByCode.set(policy.code, Math.max(latestByCode.get(policy.code) ?? 0, policy.revisionNo));
  }

  return (
    <section className="leave-policies" aria-label="Chính sách phép năm">
      {state}
      {data && (
        <>
          <div className="leave-policy-toolbar">
            <button type="button" className="button button-primary" disabled={!data.annualLeaveActive}
              onClick={() => setAction({ mode: "create" })}>
              Tạo chính sách phép năm
            </button>
            <span>Ngày nghiệp vụ {date(data.businessDate)}</span>
          </div>
          {!data.annualLeaveActive && <Alert type="warning">Loại phép năm đã ngừng hoạt động. Cần kích hoạt lại loại nghỉ để tạo chính sách.</Alert>}
          {data.policies.length ? (
            <TableScroll className="leave-type-table" label="Danh sách chính sách phép năm">
              <table>
                <thead>
                  <tr>
                    <th scope="col">Chính sách</th>
                    <th scope="col">Ngày phép năm</th>
                    <th scope="col">Tích lũy tháng</th>
                    <th scope="col">Chuyển năm tối đa</th>
                    <th scope="col">Phiên bản / Hiệu lực</th>
                  </tr>
                </thead>
                <tbody>
                  {data.policies.map((policy) => {
                    const status = policy.effectiveFrom > data.businessDate
                      ? "Chờ hiệu lực"
                      : policy.effectiveTo && policy.effectiveTo <= data.businessDate
                        ? "Đã kết thúc"
                        : "Đang hiệu lực";
                    const canRevise = data.annualLeaveActive && policy.effectiveTo &&
                      policy.revisionNo === latestByCode.get(policy.code);
                    return (
                      <tr key={policy.id}>
                        <td><strong>{policy.name}</strong><small>{policy.code}</small></td>
                        <td>{days.format(policy.annualEntitlementDays)} ngày</td>
                        <td>{days.format(policy.monthlyAccrualDays)} ngày</td>
                        <td>{days.format(policy.maxCarryForwardDays)} ngày</td>
                        <td>
                          <strong>Phiên {policy.revisionNo} · {status}</strong>
                          <small>
                            Từ {date(policy.effectiveFrom)}
                            {policy.effectiveTo ? " đến trước " + date(policy.effectiveTo) : " trở đi"}
                          </small>
                          {!policy.effectiveTo && (
                            <button type="button" className="text-button"
                              onClick={() => setAction({ mode: "close", policy })}>
                              Kết thúc hiệu lực
                            </button>
                          )}
                          {canRevise && (
                            <button type="button" className="text-button"
                              onClick={() => setAction({ mode: "create", previous: policy })}>
                              Tạo phiên bản mới
                            </button>
                          )}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </TableScroll>
          ) : (
            <EmptyState title="Chưa có chính sách phép năm"
              description={data.annualLeaveActive ? "Tạo chính sách để thiết lập mức phép và hạn mức chuyển năm." : "Danh mục hiện chưa có dữ liệu."} />
          )}
          <Alert type="info">Mức phép năm tương ứng với 12 tháng tích lũy. Hạn mức bằng 0 nghĩa là không chuyển phép sang năm sau.</Alert>
          {action && (
            <PolicyEditor action={action} businessDate={data.businessDate}
              close={() => setAction(undefined)} done={done} />
          )}
        </>
      )}
    </section>
  );
}

function PolicyEditor({ action, businessDate, close, done }: {
  action: Action;
  businessDate: string;
  close: () => void;
  done: Props["done"];
}) {
  const previous = action.mode === "create" ? action.previous : undefined;
  const [annual, setAnnual] = useState(previous ? String(previous.annualEntitlementDays) : "");
  const defaultStart = previous?.effectiveTo && previous.effectiveTo > businessDate
    ? previous.effectiveTo : businessDate;
  const [start, setStart] = useState(defaultStart);
  const monthly = annual ? Number(annual) / 12 : null;
  const title = action.mode === "close" ? "Kết thúc hiệu lực chính sách" : previous ? "Tạo phiên bản chính sách" : "Tạo chính sách phép năm";

  return (
    <Command title={title} containerClassName="leave-policy-dialog" close={close} done={done}
      cancelLabel="Hủy" submitLabel={action.mode === "close" ? "Kết thúc hiệu lực" : "Lưu chính sách"}
      submit={async (form, _, reason) => {
        try {
          if (action.mode === "close") {
            const effectiveTo = field(form, "effectiveTo");
            if (!effectiveTo || effectiveTo <= action.policy.effectiveFrom)
              throw new Error("Ngày kết thúc phải sau ngày bắt đầu hiệu lực.");
            if (effectiveTo < businessDate) throw new Error("Ngày kết thúc không được trước ngày nghiệp vụ.");
            await post(policies + "/" + action.policy.id + "/close", { effectiveTo, reason });
            return "Đã đặt ngày kết thúc cho " + action.policy.code + " · Phiên " + action.policy.revisionNo + ".";
          }

          const code = field(form, "code");
          const name = field(form, "name");
          if (!code || !name) throw new Error("Vui lòng nhập mã và tên chính sách.");
          if (!annualOptions.includes(Number(annual))) throw new Error("Vui lòng chọn số ngày phép năm.");
          if (!start || start < businessDate) throw new Error("Ngày bắt đầu không được trước ngày nghiệp vụ.");
          if (previous?.effectiveTo && start < previous.effectiveTo)
            throw new Error("Ngày bắt đầu phải từ ngày kết thúc hiệu lực của phiên trước trở đi.");
          const carry = field(form, "maxCarryForwardDays").replace(",", ".");
          if (!/^(?:\d+(?:\.(?:0+|50*))?|\.(?:0+|50*))$/.test(carry))
            throw new Error("Giới hạn chuyển năm phải từ 0 ngày và theo bước 0,5 ngày.");
          const saved = await post<Policy>(policies, {
            code, name, effectiveFrom: start, monthlyAccrualDays: monthly,
            maxCarryForwardDays: carry, reason,
          });
          return "Đã lưu " + saved.code + " · Phiên " + saved.revisionNo + ".";
        } catch (error) {
          if (error instanceof ApiRequestError && Object.keys(error.fieldErrors).length) {
            throw new Error(Object.entries(error.fieldMessages)
              .map(([key, value]) => (fieldLabels[key] ?? key) + " – " + value).join(" "), { cause: error });
          }
          throw error;
        }
      }}>
      {action.mode === "close" ? (
        <>
          <p><strong>{action.policy.name}</strong> · {action.policy.code} · Phiên {action.policy.revisionNo}</p>
          <p>Hiệu lực từ {date(action.policy.effectiveFrom)}.</p>
          <label>
            Kết thúc hiệu lực vào
            <DateTimeField name="effectiveTo" required />
          </label>
          <Alert type="warning">
            Phiên bản hết hiệu lực từ ngày đã chọn. Các phân công áp dụng từ ngày đó phải được xử lý trước khi kết thúc.
          </Alert>
        </>
      ) : (
        <>
          <label>
            Mã chính sách
            <input name="code" defaultValue={previous?.code} readOnly={Boolean(previous)} maxLength={50} required />
          </label>
          <label>
            Tên chính sách
            <input name="name" defaultValue={previous?.name} maxLength={150} required />
          </label>
          <label>
            Ngày phép năm
            <select value={annual} required onChange={(event) => setAnnual(event.target.value)}>
              <option value="" disabled>Chọn mức phép năm</option>
              {annualOptions.map((amount) => <option key={amount} value={amount}>{amount} ngày</option>)}
            </select>
          </label>
          <label>
            Tích lũy mỗi tháng
            <input value={monthly === null ? "" : days.format(monthly) + " ngày"} placeholder="Theo mức phép năm" readOnly />
          </label>
          <label>
            Giới hạn chuyển năm
            <input name="maxCarryForwardDays" inputMode="decimal" defaultValue={previous ? String(previous.maxCarryForwardDays).replace(".", ",") : ""}
              placeholder="Số ngày, ví dụ 2,5" required />
          </label>
          <label>
            Hiệu lực từ
            <DateTimeField defaultValue={defaultStart} onValue={setStart} required />
          </label>
          <label>
            Trạng thái hiệu lực
            <input value={!start || start < businessDate ? "" : start > businessDate ? "Chờ hiệu lực" : "Đang hiệu lực"} readOnly />
          </label>
        </>
      )}
    </Command>
  );
}
