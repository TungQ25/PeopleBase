import test from 'node:test';import assert from 'node:assert/strict';
import {reportDashboardSources,reportDashboardResults,validPeopleMetrics,validContractMetrics} from '../src/dashboard/reportMetrics.ts';
import {selectDashboardWidgets} from '../src/dashboard/widgets.ts';
const g=(permission,scope='ORGANIZATION')=>({permission,scope,source:'CONFIGURED_ROLE'});
const people={meta:{state:'AVAILABLE',definition:'HR_CURRENT_SNAPSHOT_V1',businessDate:'2026-12-31',timezone:'UTC'},summary:{total:17,activeHeadcount:12,employedHeadcount:14}};
const contracts={meta:{state:'AVAILABLE',definition:'H03_CURRENT_PERSISTED_AND_DATE_SEMANTICS_V1',businessDate:'2026-12-31',timezone:'UTC'},summary:{total:6,expiringSoon:2},availability:{expiryWarningDays:'30'}};
test('source endpoints follow independent HR nonSELF and H03 ORGANIZATION permission',()=>{
 assert.deepEqual(reportDashboardSources([g('employee.view','TEAM'),g('contract.view','TEAM')]),{people:true,contracts:false});
 assert.deepEqual(reportDashboardSources([g('employee.view','SELF')]),{people:false,contracts:false});
 assert.deepEqual(reportDashboardResults([],{people,contracts}),[]);
});
test('report widgets reuse source counts with explicit employed/active and approved warning definitions',()=>{
 const out=reportDashboardResults([g('employee.view'),g('contract.view')],{people,contracts});
 assert.equal(out.length,4);const selected=selectDashboardWidgets(out);assert.equal(selected.summary.length,3);
 assert.deepEqual(selected.summary.map(v=>v.value),[12,14,2]);
 assert.deepEqual(selected.summary.map(v=>v.to),['/reports?report=people&population=ACTIVE','/reports?report=people&population=EMPLOYED','/reports?report=contracts&expiringSoon=true']);
});
test('missing invalid old-definition and forbidden source data never become zero',()=>{
 for(const bad of [undefined,{...people,meta:{...people.meta,state:'UNAVAILABLE'}},{...people,summary:{total:1,activeHeadcount:3,employedHeadcount:2}},{...people,summary:{...people.summary,activeHeadcount:null}}]){
  assert.equal(validPeopleMetrics(bad),false);assert.deepEqual(reportDashboardResults([g('employee.view')],{people:bad}),[]);
 }
 assert.equal(validContractMetrics({...contracts,availability:{expiryWarningDays:'60'}}),false);
 assert.equal(validPeopleMetrics({...people,summary:{total:0,activeHeadcount:0,employedHeadcount:0}}),true);
});
test('revoked grant clears previously loaded report values and does not borrow contract scope',()=>{
 assert.deepEqual(reportDashboardResults([g('employee.view','SELF'),g('organization.view')],{people,contracts}),[]);
 const scoped=reportDashboardResults([g('employee.view','TEAM')],{people});assert.equal(scoped.length,2);
 assert.ok(scoped.every(v=>v.permissionCode==='employee.view'&&v.scopeLabel==='Trong phạm vi được xem'));
});
