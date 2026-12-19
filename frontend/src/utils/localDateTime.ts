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

export function businessClockInstant(day: string, time: string, timeZone: string) {
  const wallTime = Date.parse(`${day}T${time}:00Z`);
  if (!Number.isFinite(wallTime) || !parseValue(time,"time")) throw Error("Giờ thực tế không hợp lệ.");
  const formatter = new Intl.DateTimeFormat("en", { timeZone, timeZoneName: "longOffset" });
  const offsetAt = (value: number) => {
    const offset = formatter.formatToParts(value).find((part) => part.type === "timeZoneName")?.value;
    if (offset === "GMT") return 0;
    const match = offset?.match(/^GMT([+-])(\d{2}):(\d{2})$/);
    if (!match) throw Error("Không xác định được múi giờ nghiệp vụ.");
    return (match[1] === "-" ? -1 : 1) * (Number(match[2]) * 60 + Number(match[3])) * 60_000;
  };
  const candidates = [...new Set([wallTime-86_400_000,wallTime,wallTime+86_400_000].map(offsetAt))]
    .map((offset) => wallTime-offset).filter((value) => value+offsetAt(value) === wallTime);
  if (candidates.length !== 1) throw Error("Giờ thực tế không xác định duy nhất trong múi giờ nghiệp vụ.");
  return new Date(candidates[0]).toISOString();
}
