import { useState, useEffect, useRef, type ReactNode } from "react";
import { ApiRequestError, errorMessage } from "../../api/client";
import { Alert, Modal, EmptyState, Pagination, TableScroll } from "../../components/Common";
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
  const feedback = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (error) feedback.current?.focus();
  }, [error, busy]);
  return (
    <Modal
      title={title}
      containerClassName="ws-dialog"
      onClose={() => {
        if (!lock.current) close();
      }}
    >
      <form
        aria-busy={busy}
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
        {error && (
          <div ref={feedback} tabIndex={-1}>
            <Alert>{error}</Alert>
          </div>
        )}
        <footer>
          <button
            type="button"
            data-cancel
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
      <TableScroll className="ws-scroll" label="Kết quả danh mục lịch làm việc">
        <table>
          <thead>
            <tr>
              {heads.map((h) => (
                <th key={h} scope="col">{h}</th>
              ))}
            </tr>
          </thead>
          <tbody>{rows.slice(page * 10, page * 10 + 10)}</tbody>
        </table>
      </TableScroll>
      {pages > 1 && (
        <Pagination
          label="Phân trang danh mục lịch làm việc"
          onPrevious={page > 0 ? () => set(page - 1) : undefined}
          onNext={page < pages - 1 ? () => set(page + 1) : undefined}
        >
          Trang {page + 1} / {pages}
        </Pagination>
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
