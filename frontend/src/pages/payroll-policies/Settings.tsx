import { useState, type ReactNode } from "react";
import { Meals } from "./Meals";
import { Alert } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { organizationScope } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post, useData } from "../my-attendance/data";
import { timestamp } from "../../utils/localDateTime";
import { Dates, Decision, Filter } from "./shared";
import { range, span, type Period } from "./period";
import { root } from "./model";
type Version = Period & {
  id: number;
  versionNo: number;
  decisionAssetId: number;
  approvedAt: string;
};
type Props<T extends Version> = {
  path: string;
  permission: string;
  title: string;
  children?: ReactNode;
  detail?: (row: T) => ReactNode;
  values?: (f: FormData, rows: T[]) => Record<string, unknown>;
  version?: (f: FormData, rows: T[]) => number;
};
export function Settings<T extends Version>({
  path,
  permission,
  title,
  detail,
  children,
  values,
  version,
}: Props<T>) {
  const { can } = useAuth();
  const [on, filter] = useState(""),
    [rev, refresh] = useState(0),
    [notice, show] = useState(""),
    [open, set] = useState(false);
  const { data, state } = useData<T[]>(root + path, rev);
  const rows = data?.filter(
    (r) =>
      !on || (r.effectiveFrom <= on && (!r.effectiveTo || on < r.effectiveTo)),
  );
  return (
    <section className="panel ws-panel">
      <h2>{title}</h2>
      <Filter
        onChange={(v) => {
          filter(v);
          refresh((n) => n + 1);
          show("");
        }}
      />
      {state}
      {notice && <Alert type="success">{notice}</Alert>}
      {data && can("payroll." + permission, organizationScope) && (
        <div>
          <button className="button button-primary" onClick={() => set(true)}>
            Đăng ký phiên bản
          </button>
        </div>
      )}
      {rows?.length === 0 && <p>Chưa có phiên bản phù hợp.</p>}
      {rows?.map((r) => (
        <div key={r.id}>
          <div className="pp-row">
            <strong>
              #{r.id} · Phiên {r.versionNo}
            </strong>
            <span>{span(r)}</span>
            <span>Quyết định #{r.decisionAssetId}</span>
            <span>{timestamp(r.approvedAt)}</span>
          </div>
          {detail?.(r)}
        </div>
      ))}
      {open && data && (
        <Command
          title={title + " · Phiên bản mới"}
          close={() => set(false)}
          done={(s) => {
            show(s);
            refresh((n) => n + 1);
          }}
          submit={async (f, _, reason) => {
            const expectedLastVersion = version
              ? version(f, data)
              : Math.max(0, ...data.map((r) => r.versionNo));
            const r = await post<T>(root + path, {
              expectedLastVersion,
              ...range(f),
              decisionAssetId: Number(field(f, "asset")),
              reason,
              ...values?.(f, data),
            });
            return (
              "Đã đăng ký #" +
              r.id +
              " · Phiên " +
              r.versionNo +
              " · " +
              span(r)
            );
          }}
        >
          <p>
            Ghi chính thức một phiên bản mới. Ngày bắt đầu không được trong quá
            khứ.
          </p>
          {children}
          <Dates />
          <Decision />
        </Command>
      )}
    </section>
  );
}

export function Work() {
  return (
    <Settings
      title="Chính sách quy đổi công"
      path="work-credit-policies"
      permission="manage_work_credit_policy"
      detail={(r) => <Meals id={r.id} />}
    />
  );
}
