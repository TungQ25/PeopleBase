import { useSearchParams } from "react-router-dom";
import { sourceTarget } from "./model";

export function useSourceTarget() {
  const [params, setParams] = useSearchParams();
  const target = sourceTarget(params);
  function closeTarget() {
    const next = new URLSearchParams(params);
    next.delete("employeeId");
    next.delete("requestId");
    setParams(next, { replace: true });
  }
  return { params, target, closeTarget };
}
