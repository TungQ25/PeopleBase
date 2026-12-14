import { useState, useEffect, useRef, type ReactNode } from "react";
import { request, ApiRequestError, errorMessage } from "../../api/client";
import {
  Alert,
  Modal,
  LoadingState,
  EmptyState,
} from "../../components/Common";
import { Icon } from "../../components/Icon";
export type Saved = (message: string) => void;
export function date(value?: string | null) {
  return value ? value.split("-").reverse().join("/") : "Không giới hạn";
}
export const root = "/api/attendance/";
export function useList<T>(path: string | null, revision = 0) {
  const [attempt, retry] = useState(0);
  const key = JSON.stringify([path, attempt, revision]);
  const [result, set] = useState<{ key: string; data?: T; error?: string }>();
  useEffect(() => {
    if (!path) return;
    const controller = new AbortController();
    request<T>(path, { signal: controller.signal })
      .then((data) => {
        if (!controller.signal.aborted) set({ key, data });
      })
      .catch((e) => {
        if (!controller.signal.aborted) set({ key, error: errorMessage(e) });
      });
    return () => controller.abort();
  }, [path, key]);
  const current = result?.key === key ? result : undefined;
  return {
    data: current?.data,
    state: !path ? null : current?.error ? (
      <Alert>
        {current.error}{" "}
        <button className="text-button" onClick={() => retry((n) => n + 1)}>
          Thử lại
        </button>
      </Alert>
    ) : !current ? (
      <LoadingState label="Đang tải dữ liệu…" />
    ) : null,
  };
}
export function post<T>(path: string, body: unknown) {
  return request<T>(root + path, {
    method: "POST",
    body: JSON.stringify(body),
  });
}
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
  disabled = false,
}: {
  title: string;
  children: ReactNode;
  close: () => void;
  save: (form: Record<string, string>) => Promise<void>;
  submit?: string;
  disabled?: boolean;
}) {
  const [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  const lock = useRef(false);
  return (
    <Modal
      title={title}
      containerClassName="ws-dialog"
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
              rows={2}
              onChange={(e) =>
                e.target.setCustomValidity(
                  e.target.value.trim() ? "" : "Cần nhập lý do",
                )
              }
            />
          </label>
        </fieldset>
        {error && <Alert>{error}</Alert>}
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
