import { useState, type ReactNode } from "react";
import { Alert, EmptyState } from "../../components/Common";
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
  editorTitle: string;
  children?: ReactNode;
  detail?: (row: T) => ReactNode;
  actions?: ReactNode;
  values?: (f: FormData, rows: T[]) => Record<string, unknown>;
  version?: (f: FormData, rows: T[]) => number;
};
export function Settings<T extends Version>({
  path,
  permission,
  title,
  editorTitle,
  detail,
  actions,
  children,
  values,
  version,
}: Props<T>) {
  const { can } = useAuth();
  const [selected, select] = useState<number>();
  const [on, filter] = useState(""),
    [rev, refresh] = useState(0),
    [notice, show] = useState(""),
    [open, set] = useState(false);
  const { data, state } = useData<T[]>(root + path, rev);
  const rows = data?.filter(
    (r) =>
      !on || (r.effectiveFrom <= on && (!r.effectiveTo || on < r.effectiveTo)),
  );
  const row = rows?.find((item) => item.id === selected) ?? rows?.[0];
  return (
    <section className="pp-catalog pp-work-policy" aria-label={title}>
      <h2>{title}</h2>
      <Filter
        key={rev}
        onChange={(v) => {
          filter(v);
          show("");
        }}
      />
      {state}
      {notice && <Alert type="success">{notice}</Alert>}
      {rows?.length === 0 && <EmptyState title="Không có phiên bản phù hợp" description="Tra cứu ngày khác hoặc xem tất cả." />}
      {row && <div className="panel pp-policy-version">
        <label>Phiên bản / Hiệu lực
          <select aria-label={"Phiên bản " + title.toLowerCase()} value={row.id}
            onChange={(event) => select(Number(event.target.value))}>
            {rows?.map((item) => <option key={item.id} value={item.id}>
              #{item.id} · Phiên {item.versionNo} · {span(item)}
            </option>)}
          </select>
        </label>
        <small>Quyết định #{row.decisionAssetId} · {timestamp(row.approvedAt)}</small>
        {detail?.(row)}
      </div>}
      <div className="ws-tools">
        {data && can("payroll." + permission, organizationScope) && (
          <button type="button" className="button button-primary" onClick={() => set(true)}>Đăng ký phiên bản</button>
        )}
        {actions}
      </div>
      {open && data && (
        <Command
          title={editorTitle}
          containerClassName="pp-catalog-dialog pp-assignment-dialog"
          submitLabel="Lưu phiên bản"
          close={() => set(false)}
          done={(s) => {
            show(s);
            filter("");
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
            select(r.id);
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
          {!version && <label>Phiên bản mới<input readOnly value={Math.max(0, ...data.map((r) => r.versionNo)) + 1} /></label>}
          <Dates />
          {children}
          <Decision />
        </Command>
      )}
    </section>
  );
}
