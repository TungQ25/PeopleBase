import { displayValue } from "../../utils/localDateTime";
import { Publication } from "./Publication";
import { useState } from "react";
import { useData } from "../my-attendance/data";
import { Alert } from "../../components/Common";
import { money, labels, type Context } from "./model";
import { Slip, type Detail, type Version } from "./Slip";
type Query = { employee: number; purpose: string };
export function Payslips({ ctx }: { ctx: Context }) {
  const [query, set] = useState<Query>();
  return (
    <>
      <h3>Phiếu lương theo nhân viên</h3>
      <form
        className="ws-tools"
        onSubmit={(e) => {
          e.preventDefault();
          const f = new FormData(e.currentTarget);
          set({
            employee: Number(f.get("employee")),
            purpose:
              "?purpose=" + encodeURIComponent(String(f.get("purpose")).trim()),
          });
        }}
      >
        <label>
          ID nhân viên
          <input
            name="employee"
            type="number"
            required
            min="1"
            max={Number.MAX_SAFE_INTEGER}
          />
        </label>
        <label>
          Mục đích tra cứu
          <input
            name="purpose"
            required
            pattern=".*\S.*"
            maxLength={2000}
            placeholder="Kiểm tra phiếu lương"
          />
        </label>
        <button className="button button-primary">Tra cứu phiếu</button>
      </form>
      {query && <History key={JSON.stringify(query)} ctx={ctx} query={query} />}
    </>
  );
}
function History({ ctx, query: q }: { ctx: Context; query: Query }) {
  const [pages, page] = useState<number[]>([]),
    [row, set] = useState<Version>();
  const path = ctx.path + "/employees/" + q.employee + "/payslips";
  const { data, state } = useData<{
    items: Version[];
    nextBeforeRunVersion: number | null;
  }>(
    path +
      q.purpose +
      (pages.length ? "&beforeRunVersion=" + pages.at(-1) : ""),
  );
  return (
    <>
      {state}
      {data && (
        <>
          <h3>
            Nhân viên #{q.employee} · {ctx.period.code}
          </h3>
          {!data.items.length && <p>Chưa có phiếu lương.</p>}
          {data.items.map((v) => (
            <div className="pr-box" key={v.payslipId}>
              <strong>
                Phiếu #{v.payslipId} · Lần tính v{v.runVersion} ·{" "}
                {labels[v.runStatus] ??
                  (v.runStatus === "SUPERSEDED"
                    ? "Đã thay thế"
                    : v.runStatus)}{" "}
                {v.selected && "· Được chọn"}
              </strong>
              <p>
                Bản chụp v{v.snapshotVersion} · Thực nhận {money(v.net)}
              </p>
              {v.complete ? (
                <button
                  className="text-button"
                  onClick={() => set(row === v ? undefined : v)}
                >
                  {row === v ? "Đóng phiếu" : "Xem phiếu"}
                </button>
              ) : (
                <p>Thiếu căn cứ, cần đối soát.</p>
              )}
              {row === v && (
                <View
                  path={path + "/" + v.runVersion}
                  v={v}
                  purpose={q.purpose}
                />
              )}
            </div>
          ))}
          {!!pages.length && (
            <button
              className="text-button"
              onClick={() => page(pages.slice(0, -1))}
            >
              Mới hơn
            </button>
          )}
          {data.nextBeforeRunVersion && (
            <button
              className="text-button"
              onClick={() => page([...pages, data.nextBeforeRunVersion!])}
            >
              Cũ hơn
            </button>
          )}
        </>
      )}
    </>
  );
}
function View({
  path,
  v,
  purpose,
}: {
  path: string;
  v: Version;
  purpose: string;
}) {
  const { data, state } = useData<Detail>(path + purpose);
  if (!data) return state;
  if (
    data.version.payslipId !== v.payslipId ||
    data.version.employeeId !== v.employeeId
  )
    return <Alert>Phiếu không khớp. Tra cứu lại.</Alert>;
  return (
    <>
      {data.version.complete &&
        data.version.selected &&
        data.version.runStatus === "APPROVED" && (
          <Publication path={path} purpose={purpose} v={data.version} />
        )}
      <Slip
        data={data}
        source={(id) => <Source path={path + "/sources/" + id + purpose} />}
      />
    </>
  );
}
function Source({ path }: { path: string }) {
  const [open, set] = useState(false);
  const { data, state } = useData<Record<string, string | number | null>>(
    open ? path : null,
  );
  return (
    <>
      <button className="text-button" onClick={() => set(!open)}>
        {open ? "Ẩn nguồn" : "Xem nguồn"}
      </button>
      {state}
      {data &&
        Object.entries(data)
          .filter(([, v]) => v != null)
          .map(([k, v]) => (
            <p key={k}>
              {k} · {k === "workDate" ? displayValue(String(v), "date") : v}
            </p>
          ))}
    </>
  );
}
