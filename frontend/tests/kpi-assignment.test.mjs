import assert from "node:assert/strict";
import {test} from "node:test";
import {positiveDecimal,nonnegativeDecimal,weightValid,observedInstant,cancelAction} from "../src/pages/kpi-assignment/assignmentModel.ts";
import {navigationItems,navigationState} from "../src/routes/navigation.ts";
test("weight accepts exact decimals through100 and rejects overflow without normalization",()=>{
  for(const v of ["1","0.00000000000001","99.999999999999999999999","100","0100.000"])assert.equal(weightValid(v),true,v);
  for(const v of ["0","100.000000000000000001","101","1e2","NaN","Infinity","-1","", "1000"])assert.equal(weightValid(v),false,v);
});
test("reported actual remains decimal text and observation uses UTC+07",()=>{
  assert.equal(nonnegativeDecimal("9007199254740993.123456789"),true);assert.equal(nonnegativeDecimal("0"),true);assert.equal(positiveDecimal("0.000"),false);
  assert.equal(observedInstant("2026-12-28T00:00"),"2026-12-27T17:00:00.000Z");assert.throws(()=>observedInstant("invalid"));
});
test("UI29 has a live nonSELF read route while SELF and unrelated grants stay closed",()=>{
  const item=navigationItems.find(i=>i.id==="kpi-reviews");assert.equal(item.uiId,"UI-29");assert.equal(item.availability,"implemented");
  assert.equal(navigationState([{permission:"kpi.view",scope:"SELF",source:"TEST"}],item),"hidden");
  assert.equal(navigationState([{permission:"kpi.view",scope:"TEAM",source:"TEST"}],item),"enabled");
});
test("Cancel requires server assign authority, mutable state and explicit eligibility",()=>{
  for(const status of ["DRAFT","ACTIVE"])assert.equal(cancelAction({status,canAssign:true,canCancel:true}).enabled,true);
  for(const status of ["EXEMPT","CANCELLED","UNKNOWN"])assert.equal(cancelAction({status,canAssign:true,canCancel:true}).visible,false);
  assert.equal(cancelAction({status:"ACTIVE",canAssign:false,canCancel:true}).visible,false);
  assert.equal(cancelAction({status:"ACTIVE",canAssign:true}).enabled,false);
});
test("Cancel presents dependency hints without inferring eligibility from visible Progress",()=>{
  const action=cancelAction({status:"ACTIVE",canAssign:true,canCancel:false,cancellationBlockers:["PROGRESS","EVIDENCE","REVIEW"]});
  assert.equal(action.enabled,false);assert.equal(action.reasons.length,3);assert.match(action.reasons.join(" "),/tiến độ.*minh chứng.*đánh giá/);
  assert.match(cancelAction({status:"DRAFT",canAssign:true,canCancel:false,cancellationBlockers:["FUTURE_DEPENDENCY"]}).reasons[0],/chưa được xác minh/);
});
