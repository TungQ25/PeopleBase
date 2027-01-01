export function decimalText(value:string|null|undefined){
  if(value==null)return "Chưa có số liệu";
  if(!/^-?\d+(\.\d+)?$/.test(value))return value;
  const [whole,fraction]=value.split(".");return whole.replace(/\B(?=(\d{3})+(?!\d))/g,".")+(fraction?","+fraction:"");
}
export function latestCurrentProgress<T extends {assignment_revision_no:number}>(rows:readonly T[],revision:number){return rows.filter(r=>r.assignment_revision_no===revision).at(-1);}
