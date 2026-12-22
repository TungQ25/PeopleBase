import { flushSync } from "react-dom";
import type { Context } from "./model";
// Restore the parent dialog's focus and inert state before unmounting it.
export function nested(ctx: Context, close: () => void): Context {
  return {
    ...ctx,
    close,
    done: (notice) => {
      flushSync(close);
      ctx.done(notice);
    },
  };
}
