import test from "node:test";
import assert from "node:assert/strict";
import { monthBoundaries, nextCycleState, deadlineInstant, localDeadline, needsReload } from "../src/pages/kpi-foundation/foundationModel.ts";
import { canOpenRoute } from "../src/routes/permissions.ts";
import { navigationItems } from "../src/routes/navigation.ts";

test("KPI month boundaries cover leap years and reject custom/invalid calendar periods",()=>{
  assert.deepEqual(monthBoundaries(2028,2),["2028-02-01","2028-02-29"]);
  assert.deepEqual(monthBoundaries(2027,2),["2027-02-01","2027-02-28"]);
  assert.equal(monthBoundaries(2028,13),null);assert.equal(monthBoundaries(0,1),null);
});
test("KPI cycle offers only the adjacent five-state lifecycle",()=>{
  assert.equal(nextCycleState("DRAFT"),"OPEN");assert.equal(nextCycleState("EVALUATING"),"FINALIZED");
  assert.equal(nextCycleState("ARCHIVED"),undefined);assert.equal(nextCycleState("LOCKED"),undefined);
});
test("KPI configured deadlines use explicit Ho Chi Minh offset independent of browser zone",()=>{
  assert.equal(deadlineInstant("2028-02-01T00:00"),"2028-01-31T17:00:00.000Z");
  assert.equal(localDeadline("2028-01-31T17:00:00Z"),"2028-02-01T00:00");assert.equal(deadlineInstant(""),null);
});
test("KPI unknown outcome and conflict block retries until a fresh read",()=>{
  for(const status of [0,408,409,500,503])assert.equal(needsReload(status),true);
  assert.equal(needsReload(400),false);
});
test("KPI Foundation requires its own ORGANIZATION read grant and never borrows assign authority",()=>{
  const grant=(permission,scope)=>({permission,scope,source:"TEST"});
  assert.equal(canOpenRoute([grant("kpi.view","ORGANIZATION")],"kpiFoundation"),true);
  for(const scope of ["SELF","TEAM","DEPARTMENT"])assert.equal(canOpenRoute([grant("kpi.view",scope)],"kpiFoundation"),false);
  assert.equal(canOpenRoute([grant("kpi.assign","ORGANIZATION")],"kpiFoundation"),false);
});
test("UI28 UI29 and SELF UI10 are bound while Bonus remains unopened",()=>{
  assert.equal(navigationItems.find(x=>x.id==="kpi-cycles").uiId,"UI-28");
  assert.equal(navigationItems.find(x=>x.id==="kpi-cycles").availability,"implemented");
  assert.equal(navigationItems.find(x=>x.id==="kpi-reviews").uiId,"UI-29");
  assert.equal(navigationItems.find(x=>x.id==="my-performance").uiId,"UI-10");
  assert.notEqual(navigationItems.find(x=>x.id==="kpi-bonus").availability,"implemented");
});
