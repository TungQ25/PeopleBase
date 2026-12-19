import { useState } from "react";
import { Alert, Modal } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { Command } from "../attendance/Command";
import { post, useData } from "../my-attendance/data";
import { Actions } from "./Actions";
import { Send } from "./Form";
import { OvertimeManagement } from "./OvertimeManagement";
import { OvertimeRequestEditor } from "./OvertimeRequestEditor";
import { PersonalOvertime } from "./PersonalOvertime";
import { PersonalRequestContent } from "./PersonalRequestContent";
import type { Context, Order } from "./model";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "./ot.css";

export default function Overtime({ management = false }: { management?: boolean }) {
  const { account } = useAuth();
  const key = JSON.stringify([account?.accountId,account?.grants]);
  if (management) return <OvertimeManagement key={key} />;
  return account?.employeeId ? <PersonalOvertime key={key}
    employee={account.employeeId} renderDetail={(id,ctx,write,cancel) =>
      <PersonalDetail id={id} ctx={ctx} write={write} beginCancel={cancel} />} /> : null;
}

function PersonalDetail({ id, ctx, write, beginCancel }: { id: number; ctx: Context; write: boolean; beginCancel: boolean }) {
  const { account } = useAuth();
  const { data: order, state } = useData<Order>(ctx.url + "/" + id);
  const [mode, setMode] = useState(beginCancel ? "cancel" : "");
  if (order && write && order.status === "DRAFT") {
    if (mode === "edit") return <OvertimeRequestEditor ctx={{ ...ctx, close: () => setMode("") }} order={order} />;
    if (mode === "send") return <Send ctx={ctx} order={order} />;
  }
  if (order && mode === "cancel" && order.canCancel) return (
    <Command title="Hủy đơn tăng ca" submitLabel="Xác nhận hủy đơn" cancelLabel="Quay lại"
      close={beginCancel ? ctx.close : () => setMode("")} done={ctx.done}
      submit={async (_,requestKey,reason) => {
        await post(ctx.url + "/" + order.id + "/actions", { requestKey, expectedVersion:order.version, reason, operation:"CANCEL" });
        return "Đã hủy đơn " + order.requestCode + ".";
      }}>
      <p><strong>{order.requestCode}</strong> · {order.details.length} khoảng giờ</p>
      <p>Thao tác hủy áp dụng cho toàn bộ đơn. Lịch sử xử lý vẫn được lưu.</p>
    </Command>
  );
  return (
    <Modal title="Chi tiết đơn tăng ca" containerClassName="personal-ot-dialog" onClose={ctx.close}>
      <div className="personal-ot-detail">
        {state}
        {order && <>
          <PersonalRequestContent order={order} url={ctx.url} employeeName={account?.fullName} />
          <div className="ws-tools personal-ot-footer">
            <Actions ctx={ctx} r={order} />
            {order.canCancel && <button type="button" className="button button-secondary" onClick={() => setMode("cancel")}>Hủy đơn</button>}
            {write && order.status === "DRAFT" && <>
              <button type="button" className="button button-secondary" onClick={() => setMode("edit")}>Sửa nháp</button>
              <button type="button" className="button button-primary" onClick={() => setMode("send")}>Gửi duyệt</button>
            </>}
            <button type="button" className="button button-secondary" data-cancel onClick={ctx.close}>Quay lại</button>
          </div>
          {mode === "cancel" && !order.canCancel && <Alert type="warning">Đơn hiện không đủ điều kiện hủy.</Alert>}
        </>}
      </div>
    </Modal>
  );
}
