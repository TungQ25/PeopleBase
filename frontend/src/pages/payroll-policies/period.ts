import { field } from "../attendance/field";
import { date } from "../my-attendance/format";
import { validatePeriod } from "./model";
export type Period = { effectiveFrom: string; effectiveTo: string | null };
export function span(p: Period) {
  return (
    date(p.effectiveFrom) +
    (p.effectiveTo ? " đến trước " + date(p.effectiveTo) : " · Không giới hạn")
  );
}
export function range(f: FormData) {
  const effectiveFrom = field(f, "from"),
    effectiveTo = field(f, "to") || null;
  validatePeriod(effectiveFrom, effectiveTo);
  return { effectiveFrom, effectiveTo };
}
