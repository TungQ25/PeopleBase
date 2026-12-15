import { useState } from "react";
import { DateTimeField } from "../../components/DateTimeField";
import { field } from "../attendance/field";
export function Dates() {
  return (
    <div className="ws-tools">
      <label>
        Hiệu lực từ
        <DateTimeField name="from" required />
      </label>
      <label>
        Đến trước ngày (tùy chọn)
        <DateTimeField name="to" />
      </label>
    </div>
  );
}
export function Decision() {
  return (
    <label>
      ID chứng từ quyết định lương
      <input
        name="asset"
        type="number"
        min="1"
        max={Number.MAX_SAFE_INTEGER}
        required
      />
    </label>
  );
}
export function Filter({ onChange }: { onChange: (value: string) => void }) {
  const [reset, clear] = useState(0);
  return (
    <form
      className="ws-tools"
      onSubmit={(e) => {
        e.preventDefault();
        onChange(field(new FormData(e.currentTarget), "on"));
      }}
    >
      <label>
        Hiệu lực tại ngày
        <DateTimeField key={reset} name="on" />
      </label>
      <button className="button button-secondary">Tra cứu</button>
      <button
        type="button"
        className="text-button"
        onClick={() => {
          clear((n) => n + 1);
          onChange("");
        }}
      >
        Xem tất cả
      </button>
    </form>
  );
}
