import { useId, useState } from "react";
import {
  displayValue,
  parseValue,
  type FieldKind,
} from "../utils/localDateTime";

const formats = { date: "DD/MM/YYYY", month: "MM/YYYY", time: "HH:mm" };
const examples = { date: "04/01/2027", month: "01/2027", time: "13:30" };

type Props = {
  id?: string;
  kind?: FieldKind;
  name?: string;
  defaultValue?: string;
  required?: boolean;
  disabled?: boolean;
  readOnly?: boolean;
  onValue?: (value: string) => void;
};

// Render a fixed format even when the browser defaults to US dates and AM/PM.
// Keep the API value separate so FormData always uses local ISO dates.
export function DateTimeField({
  id,
  kind = "date",
  name,
  defaultValue = "",
  required,
  disabled,
  readOnly,
  onValue,
}: Props) {
  const errorId = useId();
  const initial = displayValue(defaultValue, kind);
  const [text, setText] = useState(initial);
  const [touched, touch] = useState(false);
  const value = parseValue(text, kind);
  const format = formats[kind];
  const error =
    !text && required
      ? "Không được để trống."
      : text && !value
        ? kind === "time"
          ? "Nhập giờ từ 00:00 đến 23:59 theo định dạng HH:mm."
          : "Nhập " +
            (kind === "date" ? "ngày" : "tháng") +
            " hợp lệ theo " +
            format +
            ", ví dụ " +
            examples[kind] +
            "."
        : "";
  return (
    <>
      <input
        id={id}
        className="date-time-input"
        type="text"
        inputMode="numeric"
        autoComplete="off"
        placeholder={format}
        value={text}
        required={required}
        readOnly={readOnly}
        disabled={disabled}
        aria-invalid={!!error && touched}
        aria-describedby={touched && error ? errorId : undefined}
        ref={(node) => {
          node?.setCustomValidity(error);
        }}
        onBlur={() => touch(true)}
        onInvalid={() => touch(true)}
        onChange={(event) => {
          let next = event.target.value.trim();
          if (
            /^\d+$/.test(next) &&
            next.length === (kind === "time" ? 4 : kind === "month" ? 6 : 8)
          ) {
            next =
              next.slice(0, 2) +
              (kind === "time" ? ":" : "/") +
              (kind === "date"
                ? next.slice(2, 4) + "/" + next.slice(4)
                : next.slice(2));
          }
          setText(next);
          onValue?.(parseValue(next, kind));
        }}
      />
      {name && (
        <input
          type="hidden"
          name={name}
          disabled={disabled}
          value={kind === "time" && text === initial ? defaultValue : value}
        />
      )}
      {touched && error && (
        <span className="field-error" id={errorId}>
          {error}
        </span>
      )}
    </>
  );
}
