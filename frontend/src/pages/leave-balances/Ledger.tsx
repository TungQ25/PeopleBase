import { useState } from "react";
import { Alert, Pagination, TableScroll } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { date } from "../my-attendance/format";
import { post } from "../my-attendance/data";
import { compPolicyLabel, compDuration, type Movement } from "./compensatoryData";
import { entryAction } from "./units";
import type { Props } from "./Policies";

const names: Record<string, string> = {
  ADJUSTMENT: "Điều chỉnh",
  RESERVE: "Giữ chỗ",
  CONSUME: "Dùng phép đã giữ",
  RELEASE: "Giải phóng giữ chỗ",
  REFUND: "Hoàn do hủy đơn",
  REVERSAL: "Đảo giao dịch",
  CREDIT: "Ghi tăng nghỉ bù",
};

function reference(row: Movement) {
  if (row.confirmationId) return "Xác nhận OT #" + row.confirmationId;
  if (row.leaveRequestId) return "Đơn nghỉ #" + row.leaveRequestId;
  return "—";
}

export function Ledger({ url, id, done, timezone, history, canAdjust }: Props & {
  url: string;
  id: number;
  timezone: string;
  history: Movement[];
  canAdjust: boolean;
}) {
  const [edit,set] = useState<Movement["entry"]>();
  const [page,turn] = useState(0);
  const reversed = new Set(history.map(({entry}) => entry.reversedEntry));
  const reverse = edit && entryAction(edit,false,reversed) === "reverse";
  const title = reverse ? "Đảo giao dịch" : "Giảm nghỉ bù";
  const size = 10;
  const visible = history.slice(page*size,(page+1)*size);
  return (
    <>
      <section className="panel annual-section" aria-label="Lịch sử giao dịch nghỉ bù">
        <h2>Lịch sử giao dịch</h2>
        {visible.length ? (
          <TableScroll label="Bút toán sổ nghỉ bù">
            <table>
              <thead><tr>{["Nguồn","Nghiệp vụ","Thời lượng","Người ghi / thời điểm"].map((name) => <th key={name} scope="col">{name}</th>)}</tr></thead>
              <tbody>{visible.map((row) => (
                <tr key={row.entry.entryNo}>
                  <td>{reference(row)}<small>Giao dịch #{row.entry.entryNo}</small></td>
                  <td>{names[row.entry.kind] ?? row.entry.kind}</td>
                  <td>{row.entry.amount > 0 ? "+" : ""}{compDuration(row.entry.amount)}</td>
                  <td>Tài khoản #{row.actorId}<small>{timestamp(row.entry.recordedAt,timezone)}</small></td>
                </tr>
              ))}</tbody>
            </table>
          </TableScroll>
        ) : <p>Chưa có giao dịch nghỉ bù.</p>}
        {history.length > size && (
          <Pagination label="Phân trang giao dịch nghỉ bù" onPrevious={page>0 ? () => turn(page-1) : undefined}
            onNext={(page+1)*size<history.length ? () => turn(page+1) : undefined}>
            Trang {page+1} / {Math.ceil(history.length/size)}
          </Pagination>
        )}
      </section>
      <section className="panel annual-section" aria-label="Lịch sử kiểm toán nghỉ bù">
        <h2>Lịch sử kiểm toán</h2>
        {visible.length ? (
          <div className="comp-audit">
            {visible.map((row) => {
              const {entry} = row;
              const action = entryAction(entry,false,reversed);
              return (
                <details key={entry.entryNo}>
                  <summary>#{entry.entryNo} · {names[entry.kind] ?? entry.kind} · Còn {compDuration(entry.availableAfter)}</summary>
                  <p>{reference(row)}{row.policy && " · " + compPolicyLabel(row.policy)}</p>
                  <p>Ngày nghiệp vụ {date(entry.businessDate)} · {timestamp(entry.recordedAt,timezone)} · Tài khoản #{row.actorId}</p>
                  <p>{entry.reason} · Khả dụng {compDuration(row.availableBefore)} → {compDuration(entry.availableAfter)}</p>
                  {entry.reversedEntry && <p>Đảo giao dịch #{entry.reversedEntry}</p>}
                  {entry.sourceEntry && <p>Giao dịch nguồn #{entry.sourceEntry}</p>}
                  {reversed.has(entry.entryNo) && <p>Đã đảo</p>}
                  {canAdjust && action && (
                    <button type="button" className="text-button" onClick={() => set(entry)}>
                      {action === "reverse" ? "Đảo giao dịch" : "Giảm nghỉ bù"}
                    </button>
                  )}
                </details>
              );
            })}
          </div>
        ) : <p>Chưa có bút toán kiểm toán.</p>}
      </section>
      {edit && canAdjust && (
        <Command title={title + " · Nhân viên #" + id} containerClassName="leave-policy-dialog"
          close={() => set(undefined)} done={done} cancelLabel="Hủy"
          submit={async (form,requestKey,reason) => {
            const deltaSeconds = reverse ? -edit.amount : "-" + field(form,"seconds");
            const result = await post<{ availableSeconds: number }>(url + "/adjustments",{
              requestKey, reason, evidenceAssetId: Number(field(form,"asset")), sourceEntry: edit.entryNo, deltaSeconds,
            });
            return title + " thành công · Khả dụng " + compDuration(result.availableSeconds) + ".";
          }}>
          <p>Giao dịch #{edit.entryNo} · {compDuration(edit.amount)}</p>
          {reverse ? <Alert type="warning">Ghi giao dịch ngược {compDuration(-edit.amount)} và giữ nguyên lịch sử gốc.</Alert> : (
            <label>Thời lượng giảm (giây)<input type="number" name="seconds" min="0.000000000001" step="any" max={edit.amount} required /></label>
          )}
          <label>ID chứng từ đã lưu<input type="number" name="asset" min="1" max={Number.MAX_SAFE_INTEGER} step="1" required /></label>
        </Command>
      )}
    </>
  );
}
