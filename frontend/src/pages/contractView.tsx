import { useEffect, useState } from "react";
import { ApiRequestError, errorMessage } from "../api/client";
import type { Contract } from "../api/contracts";
import { Alert, LoadingState } from "../components/Common";
import { useAuth } from "../context/AuthContext";

export const statuses: Record<Contract["status"], string> = {
  DRAFT: "Bản nháp", PENDING_EFFECTIVE: "Chờ hiệu lực", ACTIVE: "Đang hiệu lực",
  EXPIRED: "Đã hết hạn", TERMINATED: "Đã chấm dứt", CANCELLED: "Đã hủy",
};
export const types: Record<Contract["type"], string> = {
  PROBATION: "Thử việc", FIXED_TERM: "Xác định thời hạn", INDEFINITE_TERM: "Không xác định thời hạn",
};

export function useContracts<T>(load: (key: string, signal: AbortSignal) => Promise<T>, key: string) {
  const { account } = useAuth();
  const [attempt, retry] = useState(0);
  const [result, setResult] = useState<{ account: typeof account; key: string; attempt: number; data?: T; error?: unknown }>();
  useEffect(() => {
    const controller = new AbortController();
    load(key, controller.signal).then(data => {
      if (!controller.signal.aborted) setResult({ account, key, attempt, data });
    }, error => {
      if (!controller.signal.aborted) setResult({ account, key, attempt, error });
    });
    return () => controller.abort();
  }, [account, load, key, attempt]);
  if (!result || result.account !== account || result.key !== key || result.attempt !== attempt) {
    return { state: <LoadingState /> };
  }
  if (result.data) return { data: result.data };
  const forbidden = result.error instanceof ApiRequestError && result.error.status === 403;
  return { state: <Alert>{forbidden ? "Bạn không có quyền xem hợp đồng trong phạm vi này." : errorMessage(result.error)}
    {" "}<button type="button" className="text-button" onClick={() => retry(n => n + 1)}>Thử lại</button></Alert> };
}
