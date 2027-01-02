import test from "node:test";
import assert from "node:assert/strict";
import {systemMetrics,metricState,observationRule} from "../src/pages/kpi-foundation/systemMetrics.ts";
import {nativeAssessmentBody} from "../src/pages/kpi-assignment/nativeEvidenceModel.ts";

test("explicit metric configuration retains approved source, unit and grain without custom formula",()=>{
  assert.equal(systemMetrics.length,8);
  assert.equal(new Set(systemMetrics.map(m=>m.code)).size,8);
  assert.deepEqual(systemMetrics.filter(m=>m.source==="LEAVE").map(m=>[m.code,m.unit]),[["APPROVED_LEAVE_DAYS","DAYS"]]);
  assert.deepEqual(systemMetrics.filter(m=>m.source==="OVERTIME").map(m=>[m.code,m.unit]),[["CONFIRMED_OT_MINUTES","MINUTES"]]);
  assert.equal(observationRule,"ASSIGNMENT_REVISION_WITHIN_CYCLE");
});
test("unbound, unsupported and unavailable remain distinct from authoritative availability",()=>{
  assert.equal(new Set([undefined,"UNSUPPORTED","UNAVAILABLE","AVAILABLE"].map(metricState)).size,4);
  assert.notEqual(metricState("SUPPORTED"),metricState("AVAILABLE"));
  for(const s of [undefined,"UNSUPPORTED","UNAVAILABLE"])assert.doesNotMatch(metricState(s),/^0$/);
});
test("native Verify sends only the evidence identity and never reported or client actual, outcome, manual or override score",()=>{
  const capture={status:"AVAILABLE",evidenceId:42,bundleId:7,verifiedActual:"0",authoritativeZero:true};
  const body=nativeAssessmentBody("exact-version",{assignment_id:8,revision_no:3},capture," native zero ","idempotent");
  assert.deepEqual(body,{version:"exact-version",assignmentId:8,assignmentRevision:3,evidenceId:42,reason:"native zero",idempotencyKey:"idempotent"});
  assert.throws(()=>nativeAssessmentBody("v",{assignment_id:8,revision_no:3},undefined,"r","key"));
  assert.throws(()=>nativeAssessmentBody("v",{assignment_id:8,revision_no:3},{...capture,status:"UNAVAILABLE"},"r","key"));
  assert.deepEqual(nativeAssessmentBody("v",{assignment_id:8,revision_no:3},{...capture,verifiedActual:"9007199254740993.123456789"},"r","key"),{version:"v",assignmentId:8,assignmentRevision:3,evidenceId:42,reason:"r",idempotencyKey:"key"});
});
