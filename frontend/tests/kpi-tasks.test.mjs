import assert from "node:assert/strict";
import {test} from "node:test";
import {canOpenRoute,kpiTaskKinds} from "../src/routes/permissions.ts";
import {kpiTaskDestination,kpiSourceSelection} from "../src/pages/my-tasks/kpiTaskModel.ts";
const g=(permission,scope="TEAM")=>({permission,scope});
for(const [kind,pair] of [["MANAGER_REVIEW",["kpi.view","kpi.review"]],["HR_APPROVAL",["kpi.view","kpi.approve"]],["BONUS_APPROVAL",["kpi.bonus_view","kpi.bonus_approve"]]]){
  test(kind+" requires live module-specific read/action nonSELF visibility",()=>{
    const grants=pair.map(p=>g(p));assert.deepEqual(kpiTaskKinds(grants),[kind]);assert.equal(canOpenRoute(grants,"tasks"),true);
    for(const insufficient of [grants.slice(0,1),grants.slice(1),pair.map(p=>g(p,"SELF")),[g("workflow.view"),g("workflow.approve")]])assert.deepEqual(kpiTaskKinds(insufficient),[]);
  });
}
test("KPI source links retain exact positive int64 identities and native version route",()=>{
  for(const [kind,path,param] of [["MANAGER_REVIEW","/kpi-reviews","reviewVersionId"],["HR_APPROVAL","/kpi-reviews","reviewVersionId"],["BONUS_APPROVAL","/kpi-bonus","proposalId"]]){
    const task={kind,sourceId:"9007199254740993",employeeId:"9223372036854775807",cycleId:"15"},url=new URL(kpiTaskDestination(task),"http://local");
    assert.equal(url.pathname,path);assert.equal(url.searchParams.get(param),task.sourceId);assert.equal(url.searchParams.get("employeeId"),task.employeeId);
    for(const invalid of ["0","-1","1.5","9223372036854775808","NaN"])assert.equal(kpiTaskDestination({...task,sourceId:invalid}),undefined);
  }
});
test("native numeric command UI rejects unsafe source IDs rather than round into another request",()=>{
  assert.equal(kpiSourceSelection(new URLSearchParams(),"proposalId"),undefined);
  for(const bad of ["9007199254740993","0","abc","-1"])assert.equal(kpiSourceSelection(new URLSearchParams({proposalId:bad,employeeId:"101",cycleId:"1"}),"proposalId"),null);
  assert.deepEqual(kpiSourceSelection(new URLSearchParams({reviewVersionId:"51",employeeId:"102",cycleId:"9"}),"reviewVersionId"),{id:51,employee:102,cycle:9});
});
