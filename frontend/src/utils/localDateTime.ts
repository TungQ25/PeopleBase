export type FieldKind = "date" | "month" | "time";

export function displayValue(value: string, kind: FieldKind) {
  return kind === "time"
    ? value.slice(0, 5)
    : value.split("-").reverse().join("/");
}

export function parseValue(text: string, kind: FieldKind) {
  if (kind === "time")
    return /^([01]\d|2[0-3]):[0-5]\d$/.test(text) ? text : "";
  const full = kind === "month" ? "01/" + text : text;
  if (!/^\d{2}\/\d{2}\/\d{4}$/.test(full) || full.endsWith("0000")) return "";
  const iso = full.split("/").reverse().join("-");
  const date = new Date(iso + "T00:00:00Z");
  if (
    !Number.isFinite(date.getTime()) ||
    date.toISOString().slice(0, 10) !== iso
  )
    return "";
  return kind === "month" ? iso.slice(0, 7) : iso;
}

export function timestamp(value: string, timeZone = "Asia/Ho_Chi_Minh") {
  return new Intl.DateTimeFormat("en-GB", {
    timeZone,
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  }).format(new Date(value));
}
