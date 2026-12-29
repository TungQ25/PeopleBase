import {test} from "node:test";
import assert from "node:assert/strict";
import {reviewActionBody} from "../src/pages/kpi-assignment/reviewModel.ts";
test("Review decisions preserve exact source version and idempotency identity without score or rating input",()=>{
  assert.deepEqual(reviewActionBody("source-sha","APPROVE"," checked ","same-key"),{version:"source-sha",action:"APPROVE",reason:"checked",idempotencyKey:"same-key"});
  assert.equal("reviewerId" in reviewActionBody("v","LOCK","reason","key"),false);
  assert.throws(()=>reviewActionBody("v","RETURN_FOR_REVISION"," ","key"));
  assert.equal(reviewActionBody("v","SUBMIT"," ","key").reason,null);
});
test("reroute requires explicit selected reviewer and retains audit reason",()=>{
  assert.throws(()=>reviewActionBody("v","REROUTE","reason","key"));assert.throws(()=>reviewActionBody("v","REROUTE","reason","key","other"));
  assert.deepEqual(reviewActionBody("v","REROUTE","Alternate reviewer","key","103"),{version:"v",action:"REROUTE",reason:"Alternate reviewer",idempotencyKey:"key",reviewerId:103});
  assert.deepEqual(reviewActionBody("v","CORRECT","Controlled alternate","key","103"),{version:"v",action:"CORRECT",reason:"Controlled alternate",idempotencyKey:"key",reviewerId:103});
  assert.throws(()=>reviewActionBody("v","CORRECT","reason","key","invalid"));
});

test("cancel preserves exact approved source token and requires an audit reason",()=>{
  assert.throws(()=>reviewActionBody("approved-sha","CANCEL"," ","cancel-key"));
  assert.deepEqual(reviewActionBody("approved-sha","CANCEL"," Preserve approval lineage ","cancel-key"),{
    version:"approved-sha",action:"CANCEL",reason:"Preserve approval lineage",idempotencyKey:"cancel-key",
  });
});
