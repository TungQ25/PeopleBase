import { useState, useEffect, useRef } from "react";
import { downloadHtml,downloadWorkbook } from "../../api/client";
import { Alert } from "../../components/Common";
import { message } from "../my-attendance/data";
export function Download({ path, workbook=false }: { path: string,workbook?:boolean }) {
  const [busy, set] = useState(false),
    [error, fail] = useState("");
  const controller = useRef<AbortController | null>(null);
  useEffect(() => () => controller.current?.abort(), [path]);
  return (
    <>
      <button
        className="text-button"
        disabled={busy}
        onClick={async () => {
          const c = new AbortController();
          controller.current = c;
          set(true);
          fail("");
          try {
            const blob = await (workbook?downloadWorkbook:downloadHtml)(path, c.signal);
            if (c.signal.aborted) return;
            const a = document.createElement("a");
            a.href = URL.createObjectURL(blob);
            a.download = workbook?"bao-cao-luong.xlsx":"phieu-luong.html";
            a.click();
            setTimeout(() => URL.revokeObjectURL(a.href), 1000);
          } catch (e) {
            if (!c.signal.aborted) fail(message(e));
          } finally {
            set(false);
          }
        }}
      >
        {busy ? "Đang tải…" : workbook?"Xuất Excel":"Tải phiếu HTML"}
      </button>
      {error && <Alert>{error}</Alert>}
    </>
  );
}
