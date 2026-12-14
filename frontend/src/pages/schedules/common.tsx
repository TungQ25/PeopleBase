import { timestamp } from "../../utils/localDateTime";
import { useState, useEffect, useRef, type ReactNode } from "react";
import { ApiRequestError, errorMessage } from "../../api/client";
import { Alert, Modal, EmptyState } from "../../components/Common";
import { Icon } from "../../components/Icon";
export type Saved = (message: string) => void;
export function Add({
  children,
  click,
}: {
  children: ReactNode;
  click: () => void;
}) {
  return (
    <button className="button button-primary" onClick={click}>
      <Icon name="plus" />
      {children}
    </button>
  );
}
export function Editor({
  title,
  children,
  close,
  save,
  submit = "Lưu",
  hint,
  afterReason,
  disabled = false,
}: {
  title: string;
  children: ReactNode;
  close: () => void;
  save: (form: Record<string, string>) => Promise<void>;
  submit?: string;
  hint?: ReactNode;
  afterReason?: ReactNode;
  disabled?: boolean;
}) {
  const [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  const lock = useRef(false);
  const feedback = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (error) feedback.current?.focus();
  }, [error, busy]);
  return (
    <Modal
      title={title}
      containerClassName={hint ? "ws-dialog ws-config-dialog" : "ws-dialog"}
      onClose={() => {
        if (!lock.current) close();
      }}
    >
      <form
        onSubmit={async (e) => {
          e.preventDefault();
          if (lock.current || disabled) return;
          lock.current = true;
          setBusy(true);
          setError("");
          try {
            await save(
              Object.fromEntries(new FormData(e.currentTarget)) as Record<
                string,
                string
              >,
            );
          } catch (e) {
            const details =
              e instanceof ApiRequestError
                ? Object.entries(e.fieldErrors).map(
                    ([key, value]) => key + " · " + value,
                  )
                : [];
            setError([errorMessage(e), ...details].join(" — "));
          } finally {
            lock.current = false;
            setBusy(false);
          }
        }}
      >
        <fieldset disabled={busy}>
          {children}
          <label className="wide">
            Lý do
            <textarea
              name="reason"
              required
              maxLength={2000}
              rows={hint ? 1 : 2}
              onChange={(e) =>
                e.target.setCustomValidity(
                  e.target.value.trim() ? "" : "Cần nhập lý do",
                )
              }
            />
          </label>
          {afterReason}
          {hint && <div className="wide ws-note">{hint}</div>}
        </fieldset>
        {error && (
          <div ref={feedback} tabIndex={-1}>
            <Alert>{error}</Alert>
          </div>
        )}
        <footer>
          <button
            type="button"
            className="button button-secondary"
            disabled={busy}
            onClick={close}
          >
            Hủy
          </button>
          <button disabled={busy || disabled} className="button button-primary">
            {busy ? "Đang lưu…" : submit}
          </button>
        </footer>
      </form>
    </Modal>
  );
}
export function Table({
  heads,
  rows,
  empty = "Chưa có dữ liệu",
}: {
  heads: string[];
  rows: ReactNode[];
  empty?: string;
}) {
  const [index, set] = useState(0);
  const pages = Math.ceil(rows.length / 10),
    page = Math.min(index, pages - 1);
  if (!rows.length)
    return (
      <EmptyState
        title={empty}
        description="Kiểm tra bộ lọc hoặc chọn phạm vi khác."
      />
    );
  return (
    <>
      <div className="ws-scroll">
        <table>
          <thead>
            <tr>
              {heads.map((h) => (
                <th key={h}>{h}</th>
              ))}
            </tr>
          </thead>
          <tbody>{rows.slice(page * 10, page * 10 + 10)}</tbody>
        </table>
      </div>
      {pages > 1 && (
        <div className="ws-bar">
          <button disabled={!page} onClick={() => set(page - 1)}>
            Trước
          </button>
          Trang {page + 1} / {pages}
          <button disabled={page === pages - 1} onClick={() => set(page + 1)}>
            Sau
          </button>
        </div>
      )}
    </>
  );
}
export function Identity() {
  return (
    <>
      <label>
        Mã
        <input name="code" required maxLength={50} />
      </label>
      <label>
        Tên
        <input name="name" required maxLength={150} />
      </label>
    </>
  );
}
export type Creation = { createdAt: string; createdById: number | null };
export function CreationHistory({
  entries,
}: {
  entries: (Creation & { title: string; id: number })[];
}) {
  const list = entries
    .filter((e) => e.createdAt)
    .sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt));
  return (
    <div className="ws-history">
      <h3>Lịch sử tạo bản ghi</h3>
      {!list.length ? (
        <small>Chưa có thông tin tạo bản ghi.</small>
      ) : (
        <>
          <p>
            {list[0].title} · {timestamp(list[0].createdAt)}
            {list[0].createdById != null
              ? " · Tài khoản #" + list[0].createdById
              : ""}
          </p>
          {list.length > 1 && (
            <details>
              <summary>Xem tất cả ({list.length})</summary>
              <Table
                heads={["Bản ghi", "Thời điểm tạo", "Tài khoản"]}
                rows={list.map((e) => (
                  <tr key={e.id}>
                    <td>{e.title}</td>
                    <td>{timestamp(e.createdAt)}</td>
                    <td>{e.createdById != null ? "#" + e.createdById : "—"}</td>
                  </tr>
                ))}
              />
            </details>
          )}
        </>
      )}
    </div>
  );
}
