import test from 'node:test';
import assert from 'node:assert/strict';
import {canReadPeopleReport,canReadContractReport,canReadMovementReport,canReadKPIReport,currentReportPath,currentReportDrilldown,movementReportPath,kpiReportPath,reportDecimal} from '../src/pages/reports/peopleReportModel.ts';
import {canOpenRoute} from '../src/routes/permissions.ts';
const grant=(permission,scope='ORGANIZATION',source='CONFIGURED_ROLE')=>({permission,scope,source});
test('Vietnamese decimal display preserves every digit and distinguishes missing from zero',()=>{
 assert.equal(reportDecimal('115.1250000000000000001'),'115,1250000000000000001');
 assert.equal(reportDecimal('9007199254740993.12345'),'9.007.199.254.740.993,12345');
 assert.equal(reportDecimal('0'),'0');assert.equal(reportDecimal(undefined),'Chưa khả dụng');assert.equal(reportDecimal('1e2'),'Chưa khả dụng');
});
test('report navigation uses the approved source permissions, never SELF or role title',()=>{
 assert.equal(canReadPeopleReport([grant('employee.view','SELF')]),false);assert.equal(canReadPeopleReport([grant('employee.view','TEAM')]),true);
 assert.equal(canReadContractReport([grant('contract.view','DEPARTMENT')]),false);assert.equal(canReadContractReport([grant('contract.view')]),true);
 assert.equal(canReadMovementReport([grant('employee.view')]),false);assert.equal(canReadMovementReport([grant('employee.view'),grant('lifecycle.view')]),true);
 assert.equal(canOpenRoute([grant('employee.view')],'reports'),true);assert.equal(canOpenRoute([grant('contract.view')],'reports'),true);
});
test('KPI report permission is independent, needs source view and cannot open SELF or export',()=>{
 assert.equal(canReadKPIReport([grant('kpi.view')]),false);assert.equal(canReadKPIReport([grant('kpi.view_report')]),false);
 assert.equal(canReadKPIReport([grant('kpi.view_report','SELF'),grant('kpi.view')]),false);
 const grants=[grant('kpi.view_report','TEAM'),grant('kpi.view','TEAM')];assert.equal(canReadKPIReport(grants),true);assert.equal(canOpenRoute(grants,'reports'),true);
});
test('current report paths preserve explicit persisted/date filters and int64 IDs, strip private query fields',()=>{
 const url=new URL(currentReportPath('contracts',new URLSearchParams({departmentId:'9223372036854775807',status:'ACTIVE',timeState:'ACTIVE_PAST_END',expiringSoon:'true',salary:'secret'}),4),'https://example.test');
 assert.equal(url.searchParams.get('departmentId'),'9223372036854775807');assert.equal(url.searchParams.get('timeState'),'ACTIVE_PAST_END');assert.equal(url.searchParams.get('page'),'4');assert.equal(url.searchParams.has('salary'),false);
 assert.equal(currentReportPath('people',new URLSearchParams({departmentId:'9223372036854775808'})),null);
 assert.equal(currentReportPath('people',new URLSearchParams(),-1),null);
});
test('drill-down only uses native source identity, never an arbitrary URL or sensitive label',()=>{
 assert.equal(currentReportDrilldown('people',{employeeId:'9223372036854775807',employeeName:'Hidden'}),'/employees/9223372036854775807');
 assert.equal(currentReportDrilldown('contracts',{contractId:'77',url:'https://attacker.test'}),'/contracts/77');
 assert.equal(currentReportDrilldown('people',{employeeId:'../payroll'}),null);
});
test('movement dates are explicit inclusive source filters, valid calendar dates and source kinds',()=>{
 const path=movementReportPath(new URLSearchParams({from:'2024-02-29',to:'2024-02-29',kind:'TRANSFER',teamId:'9223372036854775807'}));
 assert.ok(path.includes('from=2024-02-29&to=2024-02-29'));assert.ok(path.includes('kind=TRANSFER'));
 for(const filters of [{from:'2025-02-29',to:'2025-03-01'},{from:'2026-12-31',to:'2026-12-30'},{from:'2026-01-01',to:'2026-01-02',kind:'TURNOVER'}])assert.equal(movementReportPath(new URLSearchParams(filters)),null);
});
test('KPI source selection keeps exact cycle identity and separates result, review and bonus',()=>{
 assert.ok(kpiReportPath('9223372036854775807','RESULTS').includes('section=RESULTS'));
 assert.ok(kpiReportPath('11','BONUS','APPROVED',2).includes('status=APPROVED'));
 assert.equal(kpiReportPath('11','PROGRESS_AS_VERIFIED'),null);assert.equal(kpiReportPath('0','REVIEWS'),null);
});
