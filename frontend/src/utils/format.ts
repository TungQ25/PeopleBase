const numbers = new Intl.NumberFormat("vi-VN");
export function formatNumber(value: number) {
  return numbers.format(value);
}

export function initials(name?: string | null) {
  const value = name?.trim() || "PB";
  return value
    .split(/\s+/)
    .slice(0, 2)
    .map((part) => part[0]?.toUpperCase())
    .join("");
}

export function formatDate(value?: string | null) {
  if (!value) return "—";
  const date = new Date(`${value}T00:00:00`);
  return Number.isNaN(date.getTime())
    ? value
    : new Intl.DateTimeFormat("vi-VN", {
        day: "2-digit",
        month: "2-digit",
        year: "numeric",
      }).format(date);
}

export function formatDateTime(value?: string | null) {
  if (!value) return "Chưa từng";
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? value
    : new Intl.DateTimeFormat("vi-VN", {
        day: "2-digit",
        month: "2-digit",
        year: "numeric",
        hour: "2-digit",
        minute: "2-digit",
      }).format(date);
}

export { displayCode as titleCase } from "../locale/labels.ts";

export function formatUtc(value: string) {
  const date = new Date(/(?:Z|[+-]\d\d:\d\d)$/.test(value) ? value : value + "Z");
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString("vi-VN", { timeZone: "UTC" });
}
