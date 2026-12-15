import test from "node:test";
import assert from "node:assert/strict";
import {entryAction,seconds} from "../src/pages/leave-balances/units.ts";
import {postLoginPath} from "../src/routes/navigation.ts";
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
