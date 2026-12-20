import { useEffect, useRef, useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert, TableScroll } from "../../components/Common";
import { nonSelfScopes } from "../../routes/permissions";
import { field } from "../attendance/field";
import { EmployeePicker } from "../schedules/EmployeePicker";
import { readRate, names } from "../payroll-policies/model";
import { post, useData } from "../my-attendance/data";
import { timestamp } from "../../utils/localDateTime";
import { Entry } from "./Entry";
import { Import, ImportReceipt, type ImportResult } from "./Import";
import { DeductionRegister } from "./DeductionRegister";
import { deductionFields as fields, deductionKeys as keys, type Deduction, type InputRecord } from "./deductionModel";
import { money, type Context, type Period } from "./model";

type Manual = InputRecord & {
  componentCode: string;
  id: number;
  amount: number;
  evidenceAssetId: number | null;
};
type Current = { manual: Manual[]; deduction: Deduction | null };
export function Inputs({ ctx, periods, selectPeriod }: {
  ctx: Context; periods: Period[]; selectPeriod: (id: number) => void;
}) {
  const { can } = useAuth();
  const view = can("payroll.view_input", nonSelfScopes);
  const importAllowed = ctx.period.status === "OPEN" && can("payroll.import_input", nonSelfScopes);
  const [revision, refresh] = useState(0);
  const [importing, setImporting] = useState(false);
  const [receipt, setReceipt] = useState<ImportResult>();
  const [selection, select] = useState<{ id: number; history: boolean }>();
  const employeeHeading = useRef<HTMLHeadingElement>(null);
  useEffect(() => { if (selection) employeeHeading.current?.focus(); }, [selection]);
  return (
    <>
      <div className="ws-tools">
        <h3>Bảo hiểm và thuế</h3>
        {importAllowed && <button type="button" className="button button-primary"
          onClick={() => setImporting(true)}>Nhập Excel</button>}
      </div>
      <Alert type="info">Dòng hợp lệ được ghi chờ xác nhận, kể cả khi tệp có dòng lỗi. Số 0 phải được xác nhận rõ. Dùng số liệu thuế của đúng kỳ đang chọn.</Alert>
      {ctx.period.status !== "OPEN" && <Alert type="info">Kỳ này chỉ cho tra cứu đầu vào và lịch sử.</Alert>}
      {view && <DeductionRegister ctx={ctx} periods={periods} selectPeriod={selectPeriod}
        revision={revision} receipt={receipt} review={(id, history = false) => select({ id, history })} />}
      {!view && receipt && <ImportReceipt key={revision} result={receipt} onlyErrors={false} />}
      {importing && importAllowed && <Import ctx={ctx} close={() => setImporting(false)} done={(result) => {
        setReceipt(result);
        refresh((value) => value + 1);
      }} />}
      {view && <section className="pr-periods" aria-label="Đầu vào theo nhân viên">
        <h3 tabIndex={-1} ref={employeeHeading}>Đầu vào theo nhân viên{selection ? " #" + selection.id : ""}</h3>
        {selection ? <>
          <div><button type="button" className="text-button" onClick={() => select(undefined)}>Chọn nhân viên khác</button></div>
          <Employee key={selection.id + ":" + selection.history} id={selection.id} ctx={ctx}
            revision={revision} changed={() => refresh((value) => value + 1)} openHistory={selection.history} />
        </> : <EmployeePicker>
          {(id) => <Employee key={id} id={id} ctx={ctx} revision={revision} changed={() => refresh((value) => value + 1)} />}
        </EmployeePicker>}
      </section>}
    </>
  );
}
function Employee({ ctx, id, revision, changed, openHistory = false }: {
  ctx: Context; id: number; revision: number; changed: () => void; openHistory?: boolean;
}) {
  const { can, account } = useAuth();
  const editable = ctx.period.status === "OPEN" && account?.employeeId !== id;
  const write = editable && can("payroll.manage_input", nonSelfScopes);
  const confirm = editable && can("payroll.confirm_input", nonSelfScopes);
  const [notice, show] = useState(""),
    [mode, set] = useState(""),
    [target, select] = useState<Manual | Deduction>(),
    [component, change] = useState("PROJECT_BONUS");
  const path = ctx.path + "/inputs";
  const { data, state } = useData<Current>(path + "?employeeId=" + id, revision);
  const done = (s: string) => {
    show(s);
    changed();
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
                {d ? "Sửa bảo hiểm và thuế" : "Nhập bảo hiểm và thuế"}
              </button>
            </div>
          )}
          <History id={id} path={path} rev={revision} initiallyOpen={openHistory} />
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
              containerClassName={mode === "deductions" ? "pr-period-dialog" : undefined}
              submitLabel={mode === "deductions" ? "Lưu phiên chờ xác nhận" : undefined}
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
                <>
                  <span>Kỳ {ctx.period.code}{d ? " · Sửa từ phiên " + d.versionNo : ""}</span>
                  <div className="pr-period-form-row">
                    {keys.map((k) => <label key={k}>
                      {fields[k]} (VND)
                      <input name={k} required inputMode="numeric"
                        defaultValue={d && Number.isSafeInteger(d[k]) ? String(d[k]) : ""} />
                    </label>)}
                  </div>
                  {d && <small>Phiên mới cần xác nhận lại. Phiên cũ được giữ trong lịch sử.</small>}
                </>
              )}
              <label>
                {mode === "deductions" && d ? "Lý do sửa và nguồn số liệu" : "Nguồn số liệu"}
                <textarea name="note" required maxLength={2000} />
              </label>
            </Entry>
          )}
          {target && (
            <Entry
              title={"Xác nhận · Nhân viên #" + id}
              containerClassName={"amount" in target ? undefined : "pr-period-dialog"}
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
                  Xác nhận các khoản bằng 0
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
      {x.sourceNote && <p>{x.sourceNote}</p>}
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
function History({ path, id, rev, initiallyOpen }: {
  path: string; id: number; rev: number; initiallyOpen: boolean;
}) {
  const [open, set] = useState(initiallyOpen);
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
          {data.deductions.length > 0 && <div className="pr-period-table">
            <TableScroll label="Lịch sử phiên khấu trừ của nhân viên"><table>
              <thead><tr><th scope="col">Phiên / Nguồn</th>
                {keys.map((k) => <th scope="col" key={k}>{fields[k]}</th>)}
                <th scope="col">Người nhập</th><th scope="col">Xác nhận</th></tr></thead>
              <tbody>{data.deductions.map((d, index) => <tr key={d.versionNo}>
                <th scope="row">Phiên {d.versionNo}<small>{index === 0 ? "Hiện hành" : "Lịch sử"} · {d.importBatchId ? "Lô #" + d.importBatchId : "Nhập tay"}</small>
                  {d.sourceNote && <small>{d.sourceNote}</small>}
                </th>
                {keys.map((k) => <td key={k}>{money(d[k])}</td>)}
                <td>#{d.decision.enteredById}<small>{timestamp(d.decision.enteredAt)}</small></td>
                <td>{d.decision.confirmed ? "Đã xác nhận #" + d.decision.confirmedById : "Chờ xác nhận"}
                  {d.decision.confirmedAt && <small>{timestamp(d.decision.confirmedAt)}</small>}</td>
              </tr>)}</tbody>
            </table></TableScroll>
          </div>}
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
