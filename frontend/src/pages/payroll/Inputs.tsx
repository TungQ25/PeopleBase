import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert } from "../../components/Common";
import { nonSelfScopes } from "../../routes/permissions";
import { field } from "../attendance/field";
import { EmployeePicker } from "../schedules/EmployeePicker";
import { readRate, names } from "../payroll-policies/model";
import { post, useData } from "../my-attendance/data";
import { timestamp } from "../../utils/localDateTime";
import { Entry } from "./Entry";
import { money, type Context } from "./model";
const fields = {
  bhxhAmount: "BHXH",
  bhytAmount: "BHYT",
  bhtnAmount: "BHTN",
  pitAmount: "Thuế TNCN",
};
const keys = Object.keys(fields) as (keyof typeof fields)[];
type Item = {
  sourceNote: string;
  decision: {
    enteredById: number;
    enteredAt: string;
    confirmed: boolean;
    confirmedById: number | null;
    confirmedAt: string | null;
  };
};
type Manual = Item & {
  componentCode: string;
  id: number;
  amount: number;
  evidenceAssetId: number | null;
};
type Deduction = Item &
  Record<keyof typeof fields, number> & {
    versionNo: number;
    importBatchId: number | null;
  };
type Current = { manual: Manual[]; deduction: Deduction | null };
export function Inputs({ ctx }: { ctx: Context }) {
  return (
    <EmployeePicker>
      {(id) => <Employee key={id} id={id} ctx={ctx} />}
    </EmployeePicker>
  );
}
function Employee({ ctx, id }: { ctx: Context; id: number }) {
  const { can, account } = useAuth();
  const editable = ctx.period.status === "OPEN" && account?.employeeId !== id;
  const write = editable && can("payroll.manage_input", nonSelfScopes);
  const confirm = editable && can("payroll.confirm_input", nonSelfScopes);
  const [rev, reload] = useState(0),
    [notice, show] = useState(""),
    [mode, set] = useState(""),
    [target, select] = useState<Manual | Deduction>(),
    [component, change] = useState("PROJECT_BONUS");
  const path = ctx.path + "/inputs";
  const { data, state } = useData<Current>(path + "?employeeId=" + id, rev);
  const done = (s: string) => {
    show(s);
    reload((x) => x + 1);
  };
  const d = data?.deduction;
  const needs = ["ADVANCE_RECOVERY", "OTHER_EARNINGS"].includes(component);
  const zero =
    target &&
    ("amount" in target
      ? target.amount === 0
      : keys.some((k) => target[k] === 0));
  return (
    <>
      {state}
      {notice && <Alert type="success">{notice}</Alert>}
      {data && (
        <>
          {write && (
            <div className="ws-tools">
              <button
                className="button button-primary"
                onClick={() => set("manual")}
              >
                Thêm khoản thủ công
              </button>
              <button
                className="button button-secondary"
                onClick={() => set("deductions")}
              >
                Nhập bảo hiểm và thuế
              </button>
            </div>
          )}
          <History id={id} path={path} rev={rev} />
          <h3>Bảo hiểm và thuế</h3>
          {!d ? (
            <p>Chưa nhập khấu trừ.</p>
          ) : (
            <RecordView item={d} confirm={confirm} select={select} />
          )}
          <h3>Khoản thủ công</h3>
          {!data.manual.length && <p>Chưa có khoản thủ công.</p>}
          {data.manual.map((x) => (
            <RecordView key={x.id} item={x} confirm={confirm} select={select} />
          ))}
          {mode && (
            <Entry
              title={
                (mode === "manual" ? "Khoản thủ công" : "Bảo hiểm và thuế") +
                " · Nhân viên #" +
                id
              }
              close={() => set("")}
              submit={async (f) => {
                const sourceNote = field(f, "note");
                if (!sourceNote) throw Error("Nhập nguồn số liệu.");
                const common = { employeeId: id, sourceNote };
                if (mode === "manual") {
                  const asset = field(f, "asset"),
                    sourceKey = field(f, "key");
                  if (!sourceKey)
                    throw Error("Nhập mã nguồn duy nhất của khoản này.");
                  const r = await post<{ id: number }>(path + "/manual", {
                    ...common,
                    componentCode: component,
                    amount: readRate(field(f, "amount")),
                    evidenceAssetId: asset ? Number(asset) : undefined,
                    sourceKey,
                  });
                  done("Đã ghi khoản #" + r.id + " · Chờ xác nhận.");
                } else {
                  const r = await post<{ versionNo: number }>(
                    path + "/deductions",
                    {
                      ...common,
                      expectedLastVersion: d?.versionNo ?? 0,
                      ...Object.fromEntries(
                        keys.map((k) => [k, readRate(field(f, k))]),
                      ),
                    },
                  );
                  done(
                    "Đã ghi khấu trừ phiên " + r.versionNo + " · Chờ xác nhận.",
                  );
                }
              }}
            >
              {mode === "manual" ? (
                <>
                  <label>
                    Khoản lương
                    <select
                      value={component}
                      onChange={(e) => change(e.target.value)}
                    >
                      {[
                        "PROJECT_BONUS",
                        "OTHER_EARNINGS",
                        "ADVANCE_RECOVERY",
                        "OTHER_DEDUCTIONS",
                      ].map((c) => (
                        <option key={c} value={c}>
                          {names[c]}
                        </option>
                      ))}
                    </select>
                  </label>
                  <label>
                    Số tiền (VND)
                    <input name="amount" inputMode="numeric" required />
                  </label>
                  <label>
                    Mã nguồn duy nhất
                    <input name="key" required maxLength={255} />
                  </label>
                  <label>
                    ID chứng từ {needs ? "(bắt buộc)" : "(tùy chọn)"}
                    <input
                      name="asset"
                      type="number"
                      min="1"
                      max={Number.MAX_SAFE_INTEGER}
                      required={needs}
                    />
                  </label>
                </>
              ) : (
                keys.map((k) => (
                  <label key={k}>
                    {fields[k]} (VND)
                    <input name={k} required inputMode="numeric" />
                  </label>
                ))
              )}
              <label>
                Nguồn số liệu
                <textarea name="note" required maxLength={2000} />
              </label>
            </Entry>
          )}
          {target && (
            <Entry
              title={"Xác nhận · Nhân viên #" + id}
              close={() => select(undefined)}
              submit={async (f) => {
                const endpoint =
                  "amount" in target
                    ? "manual/" + target.id
                    : "deductions/" + target.versionNo;
                await post(path + "/" + endpoint + "/confirm", {
                  employeeId: id,
                  sourceVerified: f.has("verify"),
                  acknowledgeZero: f.has("zero"),
                });
                done("Đã xác nhận đầu vào.");
              }}
            >
              <RecordView item={target} />
              <label className="pr-check">
                <input type="checkbox" name="verify" required />
                Đã kiểm tra nguồn số liệu
              </label>
              {zero && (
                <label className="pr-check">
                  <input type="checkbox" name="zero" required />
                  Xác nhận khoản bằng 0
                </label>
              )}
            </Entry>
          )}
        </>
      )}
    </>
  );
}
function RecordView({
  item: x,
  confirm,
  select,
}: {
  item: Manual | Deduction;
  confirm?: boolean;
  select?: (x: Manual | Deduction) => void;
}) {
  const d = x.decision;
  return (
    <div className="pr-box">
      {"amount" in x ? (
        <strong>
          #{x.id} · {names[x.componentCode]} · {money(x.amount)}{" "}
          {x.evidenceAssetId && " · Chứng từ #" + x.evidenceAssetId}
        </strong>
      ) : (
        <>
          <strong>
            Phiên {x.versionNo} {x.importBatchId && " · Lô #" + x.importBatchId}
          </strong>
          {keys.map((k) => (
            <p key={k}>
              {fields[k]} · {money(x[k])}
            </p>
          ))}
        </>
      )}
      <p>{x.sourceNote}</p>
      <small>
        Nhập bởi #{d.enteredById} · {timestamp(d.enteredAt)}
      </small>
      {d.confirmed ? (
        <p>
          Đã xác nhận bởi #{d.confirmedById}{" "}
          {d.confirmedAt && timestamp(d.confirmedAt)}
        </p>
      ) : (
        <p>
          Chờ xác nhận{" "}
          {confirm && (
            <button className="text-button" onClick={() => select?.(x)}>
              Xác nhận nguồn
            </button>
          )}
        </p>
      )}
    </div>
  );
}
type HistoryData = {
  deductions: Deduction[];
  manual: Manual[];
  events: {
    action: string;
    actorId: number;
    occurredAt: string;
    sourceVerified: boolean | null;
    acknowledgeZero: boolean | null;
    versionNo: number | null;
    manualId: number | null;
    importBatchId: number | null;
  }[];
};
function History({ path, id, rev }: { path: string; id: number; rev: number }) {
  const [open, set] = useState(false);
  const { data, state } = useData<HistoryData>(
    open ? path + "/history?employeeId=" + id : null,
    rev,
  );
  return (
    <>
      <button className="text-button" onClick={() => set(!open)}>
        {open ? "Ẩn lịch sử" : "Lịch sử đầu vào"}
      </button>
      {state}
      {data && (
        <details open>
          <summary>Phiên bản và sự kiện</summary>
          {data.deductions.map((d) => (
            <RecordView key={d.versionNo} item={d} />
          ))}
          {data.manual.map((m) => (
            <RecordView key={m.id} item={m} />
          ))}
          {data.events.map((e, i) => (
            <p key={i}>
              {timestamp(e.occurredAt)} · {e.action} · #{e.actorId}{" "}
              {e.versionNo && " · Phiên " + e.versionNo}{" "}
              {e.importBatchId && " · Lô #" + e.importBatchId}{" "}
              {e.manualId && " · Khoản #" + e.manualId}{" "}
              {e.sourceVerified && " · Đã kiểm tra nguồn"}{" "}
              {e.acknowledgeZero && " · Đã xác nhận số 0"}
            </p>
          ))}
        </details>
      )}
    </>
  );
}
