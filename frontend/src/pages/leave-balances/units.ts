export function seconds(value: number) {
  const n = Math.abs(value),
    minutes = Math.floor(n / 60),
    rest = Number((n % 60).toFixed(12));
  return (
    (value < 0 ? "−" : "") +
    minutes +
    " phút" +
    (rest ? " " + rest + " giây" : "")
  );
}

export type Entry = {
  entryNo: number;
  amount: number;
  kind: string;
  reversedEntry: number | null;
  sourceEntry: number | null;
  correction: boolean;
};
export function entryAction(
  row: Entry,
  annual: boolean,
  reversed: Set<number | null>,
) {
  if (row.correction || reversed.has(row.entryNo)) return null;
  if (annual)
    return ["ACCRUAL", "ADJUSTMENT"].includes(row.kind) ? "reverse" : null;
  if (row.kind === "CREDIT" && row.amount > 0) return "reduce";
  return row.kind === "ADJUSTMENT" && row.sourceEntry && row.amount < 0
    ? "reverse"
    : null;
}
