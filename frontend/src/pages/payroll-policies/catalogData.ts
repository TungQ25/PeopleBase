import { methods, names, root } from "./model.ts";

export type CatalogEntry = {
  component: { code: string; direction: string; calculationMethod: string; rateBased: boolean };
  display: { name: string | null; revision: number; changedAt: string | null; reason: string | null };
};

export const componentCatalog = root + "pay-components/catalog";
export const presentation = (code: string) => root + "pay-components/" + encodeURIComponent(code) + "/presentation";
export const componentName = ({ component,display }: CatalogEntry) => display.name ?? names[component.code] ?? component.code;
export const directionLabel = (direction: string) => direction === "EARNING" ? "Thu nhập" : "Khấu trừ";
export const methodLabel = (method: string) => methods[method] ?? method;
export const sources: Record<string,string> = {
  assignment:"Phân bổ theo nhân viên",
  overtime:"Tăng ca đã xác nhận",
  approval:"Khoản được duyệt",
  external:"Đầu vào thuế và bảo hiểm",
};

export function componentSource({ rateBased,calculationMethod }: CatalogEntry["component"]) {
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
  return entries.filter((entry) => {
    const component = entry.component;
    return (!direction || direction === component.direction) && (!source || source === componentSource(component)) &&
      searchable([component.code,componentName(entry)].join(" ")).includes(term);
  });
}
