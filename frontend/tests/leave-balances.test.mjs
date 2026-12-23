import test from "node:test";
import assert from "node:assert/strict";
import {entryAction,seconds} from "../src/pages/leave-balances/units.ts";
import {postLoginPath} from "../src/routes/navigation.ts";
test("compensatory adjustments require a source credit and a negative amount to reverse", () => {
  const row = {entryNo: 4, kind: "ADJUSTMENT", sourceEntry: 1, amount: -30};
  for (const change of [{sourceEntry: null}, {amount: 0}, {amount: 30}, {correction: true}]) {
    assert.equal(entryAction({...row, ...change}, false, new Set()), null);
  }
  assert.equal(entryAction(row, false, new Set()), "reverse");
});

test("annual accrual and compensatory credit actions stay separate", () => {
  const accrual = {entryNo: 1, kind: "ACCRUAL", amount: 1.5};
  const credit = {entryNo: 2, kind: "CREDIT", amount: 3600};
  assert.equal(entryAction(accrual, true, new Set()), "reverse");
  assert.equal(entryAction(accrual, false, new Set()), null);
  assert.equal(entryAction(credit, true, new Set()), null);
  assert.equal(entryAction({...credit, correction: true}, false, new Set()), null);
});

test("balance console requires operational organization authority",()=>{
 const path="/leave-balances";
 for(const [permission,scope,ok] of [["leave.view","ORGANIZATION",false],["leave.manage_policy","TEAM",false],["leave.manage_policy","ORGANIZATION",true],["leave.view_compensatory","ORGANIZATION",true],["leave.administer_balance","ORGANIZATION",true],["leave.manage_assignment","ORGANIZATION",true]])
 assert.equal(postLoginPath(path,[{permission,scope}]),ok?path:"/dashboard");
});
test("annual reversals respect lineage and existing reversals",()=>{
 const row={entryNo:2,kind:"ADJUSTMENT",amount:1};
 assert.equal(entryAction(row,true,new Set()),"reverse");
 assert.equal(entryAction(row,true,new Set([2])),null);
 assert.equal(entryAction({...row,correction:true},true,new Set()),null);
 assert.equal(entryAction({...row,kind:"RESERVE"},true,new Set()),null);
});
test("compensatory credits can only be reduced and reductions reversed once",()=>{
 const row={entryNo:2,kind:"CREDIT",amount:90.5};
 assert.equal(entryAction(row,false,new Set()),"reduce");
 const reduction={...row,entryNo:3,kind:"ADJUSTMENT",sourceEntry:2,amount:-10};
 assert.equal(entryAction(reduction,false,new Set()),"reverse");
 assert.equal(entryAction(reduction,false,new Set([3])),null);
 assert.equal(seconds(90.5),"1 phút 30.5 giây");
 assert.equal(seconds(-60),"−1 phút");
});
