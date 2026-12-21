import { methods, names, root } from "./model.ts";

export type CatalogEntry = { code: string; direction: string; calculationMethod: string; rateBased: boolean };

export const componentCatalog = root + "pay-components";
export const componentDetail = (code: string) => componentCatalog + "/" + encodeURIComponent(code);
export const componentName = ({ code }: CatalogEntry) => names[code] ?? code;
export const directionLabel = (direction: string) => direction === "EARNING" ? "Thu nhập" : "Khấu trừ";
export const methodLabel = (method: string) => methods[method] ?? method;
export const sources: Record<string,string> = {
  assignment:"Phân bổ theo nhân viên",
  overtime:"Tăng ca đã xác nhận",
  approval:"Khoản được duyệt",
  external:"Đầu vào thuế và bảo hiểm",
};

export function componentSource({ rateBased,calculationMethod }: CatalogEntry) {
  if (rateBased) return "assignment";
  if (calculationMethod === "CONFIRMED_OT_RATE") return "overtime";
  if (calculationMethod === "CONFIRMED_EXTERNAL_AMOUNT") return "external";
  return "approval";
}

function searchable(value: string) {
  return value.normalize("NFD").replace(/\p{Mark}/gu,"").toLowerCase().replaceAll("đ","d");
}

export function filterCatalog(entries: CatalogEntry[],search: string,direction: string,source: string) {
  const term = searchable(search.trim());
  return entries.filter((component) => {
    return (!direction || direction === component.direction) && (!source || source === componentSource(component)) &&
      searchable([component.code,componentName(component)].join(" ")).includes(term);
  });
}
