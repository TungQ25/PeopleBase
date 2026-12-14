import { useRef, useState } from "react";
import { Alert, Modal } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { timestamp } from "../../utils/localDateTime";
import {
  clearRegistration,
  createDeviceKey,
  readCandidate,
  readCredential,
  readRegistration,
  saveCandidate,
  saveCredential,
  saveRegistration,
} from "./credential";
import { message, post, root, useData } from "./data";
import { label } from "./format";

export interface Device {
  id: number;
  employeeId: number;
  label: string;
  status: string;
  createdAt: string;
  activatedAt: string | null;
  revokedAt: string | null;
  proofReady: boolean;
}
export interface Change {
  id: number;
  employeeId: number;
  requesterId: number;
  oldDeviceId: number | null;
  newDeviceId: number;
  status: string;
  version: number;
  submittedAt: string | null;
  decidedAt: string | null;
}
export function Devices({
  revision,
  saved,
  compact,
  network,
}: {
  network?: string;
  compact?: boolean;
  revision: number;
  saved: (m: string) => void;
}) {
  const { account, can } = useAuth();
  const active = useData<Device[]>(
    root + "devices?status=ACTIVE&limit=1",
    revision,
  );
  const changes = useData<Change[]>(
    can("attendance.create_device_change", ["SELF"])
      ? root + "device-change-requests?limit=20"
      : null,
    revision,
  );
  const [modal, setModal] = useState<"register" | "change" | Change | null>(
    null,
  );
  const [showHistory, setHistory] = useState(false);
  const candidate = readCandidate(account!.accountId, account!.employeeId!);
  const candidateRecord = useData<Device>(
    candidate ? root + `devices/${candidate.deviceId}` : null,
    revision,
  );
  const current = active.data?.[0];
  const proof = readCredential(
    account!.accountId,
    account!.employeeId!,
    current?.id,
  );
  const unfinished = changes.data?.find(
    (c) => c.status === "DRAFT" || c.status === "PENDING",
  );
  const changeDisabled =
    candidateRecord.data?.status !== "PENDING" ||
    candidate?.deviceId === current?.id ||
    !!unfinished;
  if (compact)
    return (
      <>
        <button
          className="button button-primary"
          onClick={() => setModal("change")}
        >
          Đổi thiết bị
        </button>
        {modal === "change" &&
          (candidate && !changeDisabled && active.data && changes.data ? (
            <ChangeDevice
              current={current}
              candidate={candidate}
              saved={saved}
              close={() => setModal(null)}
            />
          ) : (
            <Modal
              title="Yêu cầu đổi thiết bị"
              containerClassName="ma-dialog ma-form"
              onClose={() => setModal(null)}
            >
              {active.state ?? changes.state ?? candidateRecord.state ?? (
                <>
                  <DeviceFields
                    current={current?.label}
                    candidate={candidate?.label}
                    status={candidateRecord.data?.status}
                  />
                  <label>
                    Lý do
                    <textarea
                      disabled
                      rows={1}
                      placeholder="Mô tả lý do đổi thiết bị"
                    />
                  </label>
                  <ApprovalHint />{" "}
                  <p>
                    {unfinished
                      ? "Đã có đơn đổi thiết bị chưa hoàn tất. Kiểm tra tại Đơn của tôi."
                      : "Vào Tổng quan → Thiết bị chấm công để đăng ký trình duyệt mới trước khi gửi yêu cầu."}
                  </p>
                </>
              )}
              <footer className="ma-toolbar">
                <button
                  className="button button-secondary"
                  data-cancel
                  onClick={() => setModal(null)}
                >
                  Hủy
                </button>
                <button className="button button-primary" disabled>
                  Gửi yêu cầu
                </button>
              </footer>
            </Modal>
          ))}
      </>
    );
  return (
    <section className="panel ma-panel">
      <h2>Thiết bị chấm công</h2>
      {active.state ?? (
        <>
          <dl className="ma-detail">
            <dt>Thiết bị hoạt động</dt>
            <dd>{current ? current.label : "Chưa có thiết bị hoạt động"}</dd>
            <dt>Trình duyệt này</dt>
            <dd>
              {current && proof?.deviceId === current.id
                ? "Đã lưu thông tin xác thực cho thiết bị hiện hành"
                : candidate
                  ? "Đã đăng ký ứng viên, chờ được duyệt"
                  : "Chưa đăng ký trên trình duyệt này"}
            </dd>
            {network && (
              <>
                <dt>Mạng công ty</dt>
                <dd>{network}</dd>
              </>
            )}
          </dl>
          {candidate && candidate.deviceId !== current?.id && (
            <p>
              Ứng viên trên trình duyệt này: {candidate.label} ·{" "}
              {candidateRecord.data
                ? label(candidateRecord.data.status)
                : "Đang xác minh"}
              . Chưa được phép chấm công bằng ứng viên.
            </p>
          )}
          <div className="ma-toolbar">
            {can("attendance.register_device", ["SELF"]) && (
              <button
                className="button button-secondary"
                disabled={
                  !!unfinished ||
                  (!!candidate &&
                    candidate.deviceId !== current?.id &&
                    candidateRecord.data?.status !== "REVOKED" &&
                    !readRegistration(account!.accountId, account!.employeeId!))
                }
                onClick={() => setModal("register")}
              >
                {readRegistration(account!.accountId, account!.employeeId!)
                  ? "Tiếp tục đăng ký trình duyệt"
                  : "Đăng ký trình duyệt này"}
              </button>
            )}
            {can("attendance.create_device_change", ["SELF"]) && (
              <button
                className="button button-primary"
                disabled={changeDisabled}
                onClick={() => setModal("change")}
              >
                Yêu cầu đổi thiết bị
              </button>
            )}
          </div>
        </>
      )}
      {changes.state}
      {candidateRecord.state}
      {unfinished && (
        <div>
          <p>
            Đơn đổi thiết bị #{unfinished.id} · {label(unfinished.status)}.
            Thiết bị cũ giữ nguyên cho đến khi có quyết định hợp lệ.
          </p>
          <button className="text-button" onClick={() => setModal(unfinished)}>
            Xử lý đơn của tôi #{unfinished.id}
          </button>
        </div>
      )}
      <button className="text-button" onClick={() => setHistory(!showHistory)}>
        {showHistory ? "Ẩn lịch sử thiết bị" : "Lịch sử thiết bị"}
      </button>
      {showHistory && <DeviceHistory revision={revision} />}
      {modal === "register" && (
        <RegisterDevice
          activeId={current?.id}
          saved={saved}
          close={() => setModal(null)}
        />
      )}
      {modal === "change" && candidate && (
        <ChangeDevice
          current={current}
          candidate={candidate}
          saved={saved}
          close={() => setModal(null)}
        />
      )}
      {modal && typeof modal === "object" && (
        <DeviceCommand
          change={modal}
          saved={saved}
          close={() => setModal(null)}
        />
      )}
    </section>
  );
}
function RegisterDevice({
  activeId,
  saved,
  close,
}: {
  activeId?: number;
  saved: (m: string) => void;
  close: () => void;
}) {
  const { account } = useAuth();
  const a = account!.accountId,
    e = account!.employeeId!;
  const existing = readRegistration(a, e);
  const [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  const lock = useRef(false);
  return (
    <Modal
      title="Đăng ký trình duyệt chấm công"
      containerClassName="ma-dialog ma-form"
      onClose={() => {
        if (!lock.current) close();
      }}
    >
      <form
        onSubmit={async (event) => {
          event.preventDefault();
          if (lock.current) return;
          const f = new FormData(event.currentTarget);
          lock.current = true;
          setBusy(true);
          setError("");
          try {
            const previous = readCandidate(a, e);
            if (activeId && previous?.deviceId === activeId)
              saveCredential(a, e, previous);
            const registration = readRegistration(a, e) ?? {
              requestKey: crypto.randomUUID(),
              label: String(f.get("label")).trim(),
              deviceKey: createDeviceKey(),
            };
            // Persist before sending, so a lost response can be retried without losing the bearer proof.
            saveRegistration(a, e, registration);
            const device = await post<Device>(root + "devices", registration);
            saveCandidate(a, e, {
              deviceId: device.id,
              key: registration.deviceKey,
              label: device.label,
            });
            clearRegistration(a, e);
            saved(
              "Đã đăng ký ứng viên cho trình duyệt này. Cần gửi yêu cầu và chờ người có thẩm quyền duyệt để sử dụng.",
            );
            close();
          } catch (error) {
            setError(message(error));
          } finally {
            lock.current = false;
            setBusy(false);
          }
        }}
      >
        <label>
          Tên thiết bị
          <input
            name="label"
            required
            maxLength={120}
            defaultValue={existing?.label ?? ""}
            readOnly={!!existing}
            disabled={busy}
            onChange={(event) =>
              event.target.setCustomValidity(
                event.target.value.trim() ? "" : "Cần nhập tên thiết bị.",
              )
            }
          />
        </label>
        <p>
          Thông tin xác thực được tạo ngẫu nhiên và lưu trong trình duyệt cho
          tài khoản này. Không sao chép thông tin giữa các trình duyệt. Đăng ký
          chưa kích hoạt thiết bị.
        </p>
        {error && <Alert>{error}</Alert>}
        <footer className="ma-toolbar">
          <button
            type="button"
            className="button button-secondary"
            disabled={busy}
            onClick={close}
          >
            Hủy
          </button>
          <button className="button button-primary" disabled={busy}>
            {busy ? "Đang đăng ký…" : "Đăng ký ứng viên"}
          </button>
        </footer>
      </form>
    </Modal>
  );
}
function DeviceFields({
  current,
  candidate,
  status,
}: {
  current?: string;
  candidate?: string;
  status?: string;
}) {
  return (
    <>
      <label>
        Thiết bị hiện hành
        <input
          readOnly
          value={current ? current + " · Đang hoạt động" : "Chưa có"}
        />
        <small>Thông tin từ thiết bị đã đăng ký.</small>
      </label>
      <label>
        Thiết bị mới
        <input
          readOnly
          value={
            candidate
              ? candidate + " · " + label(status)
              : "Chưa đăng ký thiết bị mới"
          }
        />
        <small>Thiết bị được xác định khi đăng ký trình duyệt này.</small>
      </label>
    </>
  );
}
function ApprovalHint() {
  return (
    <p>
      Đơn được duyệt một bước. Thiết bị cũ có thể tiếp tục hoạt động đến khi
      thiết bị mới được duyệt thay thế.
    </p>
  );
}
function ChangeDevice({
  current,
  candidate,
  saved,
  close,
}: {
  current?: Device;
  candidate: { deviceId: number; label: string };
  saved: (m: string) => void;
  close: () => void;
}) {
  const [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  const lock = useRef(false);
  const pending = useRef<{
    reason: string;
    draftKey: string;
    submitKey: string;
    draft?: Change;
  } | null>(null);
  const [draft, setDraft] = useState<Change>();
  const [attempted, setAttempted] = useState(false);
  return (
    <Modal
      title="Yêu cầu đổi thiết bị"
      containerClassName="ma-dialog ma-form"
      onClose={() => {
        if (!lock.current) close();
      }}
    >
      <DeviceFields
        current={current?.label}
        candidate={candidate.label}
        status="PENDING"
      />
      <form
        onSubmit={async (event) => {
          event.preventDefault();
          if (lock.current) return;
          const reason = String(
            new FormData(event.currentTarget).get("reason"),
          ).trim();
          if (
            !pending.current ||
            (!pending.current.draft && pending.current.reason !== reason)
          )
            pending.current = {
              reason,
              draftKey: crypto.randomUUID(),
              submitKey: crypto.randomUUID(),
            };
          lock.current = true;
          setBusy(true);
          setAttempted(true);
          setError("");
          try {
            const p = pending.current;
            p.draft ??= await post<Change>(root + "device-change-requests", {
              requestKey: p.draftKey,
              newDeviceId: candidate.deviceId,
              reason: p.reason,
            });
            setDraft(p.draft);
            const receipt = await post<Change>(
              `/api/attendance/device-change-requests/${p.draft.id}/commands`,
              {
                requestKey: p.submitKey,
                expectedVersion: p.draft.version,
                action: "SUBMIT",
                reason: p.reason,
              },
            );
            saved(
              `Đã gửi đơn đổi thiết bị #${receipt.id} · ${label(receipt.status)}.`,
            );
            close();
          } catch (error) {
            setError(message(error));
          } finally {
            lock.current = false;
            setBusy(false);
          }
        }}
      >
        <label>
          Lý do
          <textarea
            name="reason"
            required
            maxLength={2000}
            rows={1}
            placeholder="Mô tả lý do đổi thiết bị"
            disabled={busy}
            readOnly={attempted}
            onChange={(event) =>
              event.target.setCustomValidity(
                event.target.value.trim() ? "" : "Cần nhập lý do.",
              )
            }
          />
        </label>
        <ApprovalHint />
        {draft && (
          <Alert type="info">
            Bản nháp #{draft.id} đã được lưu. Có thể gửi lại tại đây hoặc tiếp
            tục từ đơn của tôi sau khi tải lại.
          </Alert>
        )}
        {error && <Alert>{error}</Alert>}
        <footer className="ma-toolbar">
          <button
            type="button"
            className="button button-secondary"
            disabled={busy}
            onClick={close}
          >
            Hủy
          </button>
          <button className="button button-primary" disabled={busy}>
            {busy ? "Đang gửi…" : "Gửi yêu cầu"}
          </button>
        </footer>
      </form>
    </Modal>
  );
}
export function DeviceCommand({
  change,
  saved,
  close,
}: {
  change: Change;
  saved: (m: string) => void;
  close: () => void;
}) {
  const [action, setAction] = useState(
    change.status === "DRAFT" ? "SUBMIT" : "CANCEL",
  );
  const [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  const lock = useRef(false);
  const pending = useRef<{ signature: string; key: string } | null>(null);
  return (
    <Modal
      title={`Đơn đổi thiết bị #${change.id}`}
      containerClassName="ma-dialog ma-form"
      onClose={() => {
        if (!lock.current) close();
      }}
    >
      <p>
        Trạng thái: {label(change.status)}. Không có thao tác duyệt trên trang
        cá nhân.
      </p>
      <form
        onSubmit={async (event) => {
          event.preventDefault();
          if (lock.current) return;
          const body = {
            expectedVersion: change.version,
            action,
            reason: String(
              new FormData(event.currentTarget).get("reason"),
            ).trim(),
          };
          const signature = JSON.stringify(body);
          if (pending.current?.signature !== signature)
            pending.current = { signature, key: crypto.randomUUID() };
          lock.current = true;
          setBusy(true);
          setError("");
          try {
            const receipt = await post<Change>(
              `/api/attendance/device-change-requests/${change.id}/commands`,
              { ...body, requestKey: pending.current!.key },
            );
            saved(`Đơn #${receipt.id} · ${label(receipt.status)}.`);
            close();
          } catch (error) {
            setError(message(error));
          } finally {
            lock.current = false;
            setBusy(false);
          }
        }}
      >
        <fieldset disabled={busy}>
          <label>
            Thao tác
            <select
              value={action}
              onChange={(event) => setAction(event.target.value)}
            >
              {change.status === "DRAFT" && (
                <option value="SUBMIT">Gửi đơn nháp</option>
              )}
              <option value="CANCEL">Hủy đơn</option>
            </select>
          </label>
          <label>
            Lý do
            <textarea
              name="reason"
              required
              maxLength={2000}
              rows={3}
              onChange={(event) =>
                event.target.setCustomValidity(
                  event.target.value.trim() ? "" : "Cần nhập lý do.",
                )
              }
            />
          </label>
        </fieldset>
        {error && <Alert>{error}</Alert>}
        <footer className="ma-toolbar">
          <button
            type="button"
            className="button button-secondary"
            disabled={busy}
            onClick={close}
          >
            Đóng
          </button>
          <button className="button button-primary" disabled={busy}>
            {busy ? "Đang xử lý…" : "Xác nhận thao tác"}
          </button>
        </footer>
      </form>
    </Modal>
  );
}
function DeviceHistory({ revision }: { revision: number }) {
  const [cursors, setCursors] = useState<(number | undefined)[]>([undefined]);
  const before = cursors.at(-1);
  const list = useData<Device[]>(
    root + "devices?limit=10" + (before ? `&beforeId=${before}` : ""),
    revision,
  );
  return (
    <>
      {list.state ?? (
        <>
          {list.data?.map((d) => (
            <p key={d.id}>
              {d.label} · {label(d.status)} · {timestamp(d.createdAt)}
            </p>
          ))}
          <div className="ma-toolbar">
            <button
              className="text-button"
              disabled={cursors.length === 1}
              onClick={() => setCursors((c) => c.slice(0, -1))}
            >
              Thiết bị trước
            </button>
            <button
              className="text-button"
              disabled={list.data?.length !== 10}
              onClick={() => setCursors((c) => [...c, list.data!.at(-1)!.id])}
            >
              Thiết bị tiếp
            </button>
          </div>
        </>
      )}
    </>
  );
}
