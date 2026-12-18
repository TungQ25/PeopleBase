import { useRef, useState } from "react";
import { ApiRequestError } from "../../api/client";
import { message, post } from "../my-attendance/data";

export function useRequestMutation() {
  const lock = useRef(false);
  const last = useRef<{url:string;body:Record<string,unknown>;signature:string;key:string;keyInRequest:boolean}>(undefined);
  const [busy,setBusy] = useState(false);
  const [error,fail] = useState("");
  const [conflict,markConflict] = useState(false);
  const [retryOnly,markRetry] = useState(false);

  async function send<T>(url:string,body:Record<string,unknown>,saved:(receipt:T,key:string)=>void,keyInRequest=false) {
    if (lock.current || conflict) return;
    const signature = JSON.stringify([url,body]);
    if (retryOnly && last.current?.signature !== signature) return;
    if (last.current?.signature !== signature) last.current = {url,body,signature,key:crypto.randomUUID(),keyInRequest};
    lock.current = true;
    setBusy(true);
    fail("");
    try {
      const requestKey = last.current.key;
      const payload = keyInRequest ? {...body,request:{...(body.request as object),requestKey}} : {...body,requestKey};
      const receipt = await post<T>(url,payload);
      last.current = undefined;
      markRetry(false);
      saved(receipt,requestKey);
    } catch (error) {
      const status = error instanceof ApiRequestError ? error.status : 0;
      markConflict(status === 409);
      markRetry(status === 0 || status >= 500);
      fail(message(error));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  function retry<T>(saved:(receipt:T,key:string)=>void) {
    if (last.current) return send(last.current.url,last.current.body,saved,last.current.keyInRequest);
  }
  function reset() {fail("");markConflict(false);markRetry(false);}
  return {busy,error,fail,conflict,retryOnly,send,retry,reset,canClose:() => !lock.current};
}
