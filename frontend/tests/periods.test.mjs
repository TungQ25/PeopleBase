import test from "node:test";
import assert from "node:assert/strict";
import {cycleEnd,reconcileDates} from "../src/pages/attendance/periodRules.ts";
import {postLoginPath} from "../src/routes/navigation.ts";
import {currentReadiness} from "../src/pages/attendance/periodData.ts";
import {latestPublications,validPublicationPair} from "../src/pages/attendance/publishedPeriodData.ts";
test("period end uses configured month and exclusive coverage",()=>{
 const c={startDay:26,endDay:25,endMonthOffset:1,effectiveFrom:"2027-12-01",effectiveTo:"2028-03-01"};
 assert.equal(cycleEnd(c,"2027-12-26"),"2028-01-25");
 assert.equal(cycleEnd({...c,endDay:null},"2028-01-26"),"2028-02-29");
 assert.throws(()=>cycleEnd({...c,endDay:30},"2028-01-26"));
 assert.throws(()=>cycleEnd(c,"2028-02-26"));
 assert.throws(()=>cycleEnd(c,"2027-12-25"));
});
test("reconciliation preserves inclusive last day and refuses future and outside dates",()=>{
 const p={startDate:"2026-12-10",endDate:"2026-12-12"};
 const run=(a,b)=>reconcileDates(p,a,b,"2026-12-11");
 assert.deepEqual(run("2026-12-10","2026-12-10"),{from:"2026-12-10",to:"2026-12-11"});
 assert.throws(()=>run("2026-12-10","2026-12-12"));
 assert.throws(()=>run("2026-12-09","2026-12-11"));
});
test("period navigation needs non-self view and operational authority",()=>{
 const path="/work-schedules",grants=[{permission:"attendance.manage_period",scope:"TEAM"}];
 assert.equal(postLoginPath(path,grants),"/dashboard");
 assert.equal(postLoginPath(path,[...grants,{permission:"attendance.view",scope:"SELF"}]),"/dashboard");
 assert.equal(postLoginPath(path,[...grants,{permission:"attendance.view",scope:"TEAM"}]),path);
});

import {canPublish} from "../src/pages/attendance/periodRules.ts";
test("publication needs a matching ready review without day blockers",()=>{
 const p={id:3,version:2,state:"REVIEWING"};
 const check={periodId:3,version:2,state:"REVIEWING",ready:true,reasons:[],blockedEmployees:[]};
 assert.ok(canPublish(p,check));
 for(const patch of [{periodId:4},{state:"OPEN"},{version:1},{ready:false},{reasons:["OPEN_ISSUES"]},{blockedEmployees:[{}]}])
 assert.equal(canPublish(p,{...check,...patch}),false);
});

test("the period workspace discards readiness for a different state or version",()=>{
 const period={id:4,version:2,state:"REVIEWING"};
 const check={periodId:4,version:2,state:"REVIEWING",ready:false,blockingIssuesByCode:{INCOMPLETE:1}};
 assert.equal(currentReadiness(period,check),check);
 assert.equal(currentReadiness({...period,version:3},check),undefined);
 assert.equal(currentReadiness({...period,id:5},check),undefined);
 assert.equal(currentReadiness({...period,state:"FINALIZED"},check),undefined);
});

test("reopening requires another review and a fresh readiness result before republishing", () => {
  const reopened = { id: 3, version: 4, state: "REOPENED", currentFinalizedVersionNo: 1 };
  const check = { periodId: 3, version: 4, state: "REOPENED", ready: true, reasons: [], blockedEmployees: [] };
  assert.equal(canPublish(reopened, check), false);
  const review = { ...reopened, version: 5, state: "REVIEWING" };
  const stale = { ...check, state: "REVIEWING", version: 2 };
  assert.equal(currentReadiness(review, stale), undefined);
  assert.equal(canPublish(review, stale), false);
  assert.equal(canPublish(review, { ...stale, version: 5 }), true);
});

test("history cannot compare an unsealed or missing revision with a published one", () => {
  const versions = [{ versionNo: 1, sealed: true }, { versionNo: 2, sealed: false }, { versionNo: 3, sealed: true }];
  assert.equal(validPublicationPair(1, 2, versions), false);
  assert.equal(validPublicationPair(2, 3, versions), false);
  assert.equal(validPublicationPair(1, 4, versions), false);
  assert.equal(validPublicationPair(1, 3, versions), true);
});

test("comparison selects distinct sealed versions in chronological order",()=>{
 const versions=[{versionNo:1,sealed:true},{versionNo:2,sealed:true},{versionNo:3,sealed:false}];
 assert.deepEqual(latestPublications(versions).map(version=>version.versionNo),[2,1]);
 assert.equal(validPublicationPair(1,2,versions),true);
 assert.equal(validPublicationPair(1,3,versions),false);
 assert.equal(validPublicationPair(2,1,versions),false);
 assert.equal(validPublicationPair(2,2,versions),false);
});
