import assert from "node:assert/strict";
import {test} from "node:test";
import {decimalText,latestCurrentProgress} from "../src/pages/my-performance/myPerformanceModel.ts";
import {navigationItems,navigationState} from "../src/routes/navigation.ts";
import {canOpenRoute} from "../src/routes/permissions.ts";
test("My KPI exact decimal display does not use floating point or manufacture missing zero",()=>{
  assert.equal(decimalText("9007199254740993.123456789"),"9.007.199.254.740.993,123456789");assert.equal(decimalText("100.00"),"100,00");assert.equal(decimalText(null),"Chưa có số liệu");assert.equal(decimalText("0"),"0");
});
test("reported value never falls back to another Assignment revision or sums snapshots",()=>{
  const rows=[{assignment_revision_no:1,reported_actual:"20"},{assignment_revision_no:1,reported_actual:"30"}];
  assert.equal(latestCurrentProgress(rows,2),undefined);assert.equal(latestCurrentProgress(rows,1).reported_actual,"30");
});
test("E08 requires linked Employee and explicit SELF view, never an organization grant",()=>{
  const item=navigationItems.find(i=>i.id==="my-performance"),grant=scope=>[{permission:"kpi.view",scope,source:"CUSTOM"}];
  assert.equal(item.uiId,"UI-10");assert.equal(item.availability,"implemented");
  for(const scope of ["ORGANIZATION","TEAM","DEPARTMENT"])assert.equal(canOpenRoute(grant(scope),"myPerformance"),false);
  assert.equal(navigationState(grant("SELF"),item,undefined,{linkedEmployee:true}),"enabled");assert.equal(navigationState(grant("SELF"),item,undefined,{linkedEmployee:false}),"hidden");
});
