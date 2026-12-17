// Dedicated disposable lab only. The guarded SQL transport and API origin are shared with LIFE-02.
const assert = require('node:assert/strict');
const {sql,login,tokens,draft,cmd,actions,decision,submit,move,team,get,http,request,promote} =
  require('./life02-acceptance.cjs');

async function setup() {
  assert.equal(sql(`select count(*) from employees where id between 9201 and 9240
    and company_email like 'change%@example.test' and exists(select from teams where id=807 and code='PLAN')
    and exists(select from organization_settings where approved_at is not null and business_timezone='Asia/Ho_Chi_Minh')`),'40');
  for (const n of [0,2,4,5,7,12]) tokens.set(n,await login(n));
}

const down={type:'DEMOTION',level:'EMPLOYEE'};
const day=()=>sql('select current_date');
async function pending(employee,list,creator=7,date) {
  const d=await draft(list,employee,creator,date);
  assert.equal((await submit(d,creator)).status,'PENDING');
  return d.entry.id;
}
async function approved(employee,list,creator=7,date) {
  const id=await pending(employee,list,creator,date);
  const first=employee===9004||creator===4 ? 12 : 4;
  const current=await actions(first,id);
  assert(current.canDecide);
  const response=await cmd(first,id,'approve',decision(current));
  if(response.status==='PENDING'){
    const second=await actions(12,id);
    assert.equal(second.stepCode,'MAJOR_CEO');
    await cmd(12,id,'approve',decision(second));
  }
  const result=await get(id);
  assert.equal(result.entry.status,'APPROVED');
  assert.equal(result.entry.effectiveDate,date??day());
  assert.equal(result.entry.appliedAt,null);
  assert.equal(sql('select count(*) from workflow_applications where request_id='+id),'0');
  return result;
}

function digest(tables){
  return sql(tables.map(t=>"select '"+t+"',count(*),md5(coalesce(string_agg(to_jsonb(x)::text,'|' order by to_jsonb(x)::text),'')) from "+t+" x;").join('\n'));
}
const fixed=['employees','employee_status_periods','contracts','compensation_assignments','roles','permissions',
  'role_permissions','management_level_permissions','organization_settings','positions'];
const evidence=['approval_tasks','approval_decisions','approval_routing_events','personnel_change_requests','personnel_change_actions'];
const effects=['employee_assignments','manager_assignments','account_roles','user_accounts','workflow_applications'];
const business=()=>digest([...fixed,...evidence,...effects]);
const everything=()=>digest([...fixed,...evidence,...effects,'workflow_requests','workflow_issues','audit_logs']);
const body=(d,extra={})=>({version:d.version,confirmed:true,reason:'Synthetic effective change',...extra});
const apply=(d,n=0,expected=200,extra)=>cmd(n,d.entry.id,'apply',body(d,extra),expected);
const state=(d,n=0)=>http(n,'/'+d.entry.id+'/application-status?version='+d.version);

async function verifyApplied(d,actor,expected,execute){
  const {id,employee:{employeeId}}=d.entry;
  assert(Number.isSafeInteger(id)&&Number.isSafeInteger(employeeId));
  const immutable=digest([...fixed,...evidence]);
  const before=await request(tokens.get(0),'/employees/'+employeeId+'/assignment-history');
  const otherAssignments=()=>sql("select md5(string_agg(to_jsonb(a)::text,',' order by id)) from employee_assignments a where employee_id<>"+employeeId);
  const others=otherAssignments();
  await execute();
  const result=await get(id);
  assert.equal(result.entry.status,'APPLIED');
  assert.equal(result.entry.effectiveDate,d.entry.effectiveDate);
  assert(result.entry.appliedAt);
  assert.deepEqual(result.steps,d.steps);
  assert.equal(digest([...fixed,...evidence]),immutable);
  assert.equal(otherAssignments(),others);
  const [department,unit,level]=expected;
  assert.deepEqual([result.current.departmentId,result.current.teamId,result.current.level],expected);
  assert.equal(result.current.position,d.source.position);
  assert.equal(result.source.to,day());
  assert.equal(result.current.from,day());
  assert.notEqual(result.current.id,d.source.id);
  const history=await request(tokens.get(0),'/employees/'+employeeId+'/assignment-history');
  assert.equal(history.assignments.length,before.assignments.length+1);
  assert(history.assignments.some(x=>x.id===result.current.id&&x.from===day()));
  assert(history.assignments.some(x=>x.id===d.source.id&&x.to===day()));
  const receipt=(await state(result)).receipt;
  assert.equal(receipt.assignmentId,result.current.id);
  assert.equal(receipt.businessDate,day());
  assert.equal(receipt.appliedAt,result.entry.appliedAt);
  assert.equal(sql(`select count(*) from workflow_requests w join workflow_applications x
    on x.request_id=w.id and x.application_key=w.application_key and x.business_date=w.effective_date
    join employee_assignments a on a.source_request_id=w.id and a.employee_id=x.target_employee_id
    join personnel_change_requests p on p.request_id=w.id and p.primary_action_id=a.personnel_action_id
    join user_accounts u on u.id=x.actor_id join audit_logs l on l.entity_type='PersonnelChange'
      and l.entity_id=w.id and l.action='PERSONNEL_CHANGE_APPLIED' and l.actor_id=u.id
    where w.id=${id} and x.business_date=current_date and a.effective_from=current_date
      and a.department_id=${department} and a.team_id=${unit} and a.management_level='${level}'
      and a.position_id=p.old_position_id and ${actor?'u.employee_id='+(9000+actor):"u.account_type='SYSTEM_OWNER'"}`),'1');
  const once=everything();
  await apply(d,0,409);
  await apply(result,0,409);
  await cmd(0,id,'recover',body(result),409);
  assert.equal(everything(),once);
  console.log('PASS applied once',id,d.entry.kind,level);
  return result;
}

async function blocked(d,code,extra,n=0){
  const before=business();
  await apply(d,n,409,extra);
  const after=await get(d.entry.id);
  assert.equal(after.entry.status,'APPROVED');
  assert.equal(after.entry.appliedAt,null);
  assert.deepEqual(after.steps,d.steps);
  assert(after.issues.some(x=>x.state==='OPEN'&&x.blocking&&x.code===code));
  assert.equal(business(),before);
  assert.equal(sql("select count(*) from audit_logs where action='PERSONNEL_CHANGE_APPLY_BLOCKED' and entity_type='PersonnelChange' and entity_id="+d.entry.id),'1');
  return after;
}

async function basic(){
  const d=await approved(9201,[team]);
  const before=everything();
  assert.equal((await state(d)).canApply,true);
  for(const n of [5,7,12]){
    assert.equal((await state(d,n)).canApply,false);
    await apply(d,n,403);
  }
  for(const bad of [{confirmed:false},{reason:' '},{effectiveDate:day()},{actions:[move]},{force:true},{version:null}])
    await apply(d,0,400,bad);
  await apply(d,0,409,{version:d.version-1});
  assert.equal(everything(),before);
  const grants=digest(['account_roles','manager_assignments']);
  await verifyApplied(d,0,[801,802,'EMPLOYEE'],async()=>{
    const results=await Promise.all([apply(d,0,null),apply(d,0,null)]);
    assert.deepEqual(results.sort(),[200,409]);
  });
  for(const [employee,list,expected,actor] of [
    [9202,[move],[802,804,'EMPLOYEE'],4],
    [9203,[promote],[801,801,'TEAM_MANAGER'],0],
    [9204,[down],[801,801,'EMPLOYEE'],0],
    [9205,[move,promote],[802,804,'TEAM_MANAGER'],0]
  ]){
    const change=await approved(employee,list);
    await verifyApplied(change,actor,expected,()=>apply(change,actor));
  }
  assert.equal(digest(['account_roles','manager_assignments']),grants);
  console.log('PASS no implicit appointments or grants');
}

module.exports={setup,approved,pending,body,state,blocked,business,verifyApplied,apply,day,everything};
async function conflicts(){
  const later=await approved(9207,[team],7,sql('select current_date+1'));
  const baseline=everything();
  const scheduled=await state(later);
  assert.equal(scheduled.state,'SCHEDULED');
  assert(!scheduled.canApply&&!scheduled.canRetry&&!scheduled.canRecover);
  await apply(later,0,409);
  assert.equal(everything(),baseline);

  const inactive=await approved(9208,[team]);
  sql('update teams set active=false where id=802');
  const before=everything();
  assert.equal((await state(inactive)).canApply,false);
  assert.equal(everything(),before);
  const failed=await blocked(inactive,'DESTINATION_INACTIVE');
  assert.equal((await state(failed)).canRetry,false);
  sql('update teams set active=true where id=802');
  assert.equal((await state(failed)).canRetry,true);
  const retried=await verifyApplied(failed,0,[801,802,'EMPLOYEE'],()=>apply(failed));
  assert(retried.issues.some(x=>x.state==='RESOLVED'&&x.resolvedAt));

  const future=await approved(9209,[team]);
  sql(`begin;
    update employee_assignments set effective_to=current_date+3 where employee_id=9209;
    insert into employee_assignments(employee_id,department_id,team_id,position_id,effective_from,management_level,reason,provenance)
    values(9209,801,801,801,current_date+3,'TEAM_MANAGER','Synthetic future','LAB_FUTURE');
    commit;`);
  await blocked(future,'FUTURE_ASSIGNMENT');
  await blocked(await approved(9210,[team]),'SAME_DAY');

  const changed=await approved(9211,[team]);
  sql(`begin;
    update employee_assignments set effective_to=current_date where employee_id=9211;
    insert into employee_assignments(employee_id,department_id,team_id,position_id,effective_from,management_level,reason,provenance)
    values(9211,801,801,801,current_date,'TEAM_MANAGER','Synthetic replacement','LAB_NEW');
    commit;`);
  const stale=await blocked(changed,'SOURCE_CHANGED');
  assert((await state(stale)).canRecover);
  const prior=business();
  await cmd(7,stale.entry.id,'recover',body(stale),403);
  await cmd(0,stale.entry.id,'recover',body(stale,{confirmed:false}),400);
  await cmd(0,stale.entry.id,'recover',body(changed),409);
  await cmd(0,stale.entry.id,'recover',body(stale));
  const recovered=await get(stale.entry.id);
  assert.equal(recovered.entry.status,'CANCELLED');
  assert.deepEqual(recovered.steps,stale.steps);
  assert.equal(recovered.entry.effectiveDate,changed.entry.effectiveDate);
  assert(recovered.issues.some(x=>x.code==='SOURCE_CHANGED'));
  assert.equal(business(),prior);
  await approved(9211,[team]);
  console.log('PASS scheduled, retry, preserved future, nonempty intervals, stale source and recovery');
}

const org=path=>'/organization/departments/'+path;
const check=path=>request(tokens.get(0),org(path)+'/deactivation-check');
async function deactivate(path,revision){
  const response=await fetch('http://127.0.0.1:18091/api'+org(path)+'/deactivate',{
    method:'POST',redirect:'error',headers:{Authorization:'Bearer '+tokens.get(0),'If-Match':'"'+revision+'"',
      'Content-Type':'application/json'},body:JSON.stringify({confirmed:true,reason:'Synthetic reservation test'})});
  return response.status;
}
async function reservation(){
  const ids=await Promise.all([pending(9212,[team]),pending(9212,[promote])]);
  const attempts=await Promise.all(ids.map(async id=>cmd(4,id,'approve',decision(await actions(4,id)),null)));
  assert.deepEqual(attempts.sort(),[200,409]);
  const requests=await Promise.all(ids.map(get));
  assert.deepEqual(requests.map(x=>x.entry.status).sort(),['APPROVED','PENDING']);
  const waiting=requests.find(x=>x.entry.status==='PENDING');
  assert.equal(waiting.steps[0].decision,null);
  assert((await actions(4,waiting.entry.id)).canDecide);
  const path='801/teams/807';
  const d=await draft([{...team,teamId:807}],9213);
  assert((await check(path)).allowed);
  await submit(d);
  assert((await check(path)).allowed);
  await cmd(4,d.entry.id,'approve',decision(await actions(4,d.entry.id)));
  const reserved=await check(path);
  assert.equal(reserved.approvedChanges,1);
  assert(!reserved.allowed);
  assert.equal(await deactivate(path,reserved.revision),409);
  const cross=await approved(9214,[{...move,departmentId:805,teamId:815}]);
  for(const location of ['805','805/teams/815','801','801/teams/801']){
    const dependency=await check(location);
    assert(dependency.approvedChanges>=1);
    assert(!dependency.allowed);
    assert.equal(await deactivate(location,dependency.revision),409);
  }
  assert.equal((await get(cross.entry.id)).entry.status,'APPROVED');
  const racePath='801/teams/806';
  const key=await pending(9215,[{...team,teamId:806}]);
  const input=decision(await actions(4,key));
  const {revision}=await check(racePath);
  const result=await Promise.all([cmd(4,key,'approve',input,null),deactivate(racePath,revision)]);
  assert.deepEqual([...result].sort(),[200,409]);
  assert.equal((await get(key)).entry.status,result[0]===200?'APPROVED':'PENDING');
  assert.equal((await check(racePath)).active,result[0]===200);
  console.log('PASS competing final approvals, pending and approved dependencies, concurrent deactivation');
}

async function revalidation(){
  const d=await approved(9216,[team]);
  assert((await state(d,4)).canApply);
  for(const [remove,restore] of [
    ["update roles set default_scope='DEPARTMENT' where code='LAB_WF_HEAD'",
      "update roles set default_scope='ORGANIZATION' where code='LAB_WF_HEAD'"],
    ['update account_roles set valid_to=clock_timestamp() where hr_appointment_id is not null',
      'update account_roles set valid_to=null where hr_appointment_id is not null']
  ]){
    sql(remove);
    try {
      const before=everything();
      assert(!(await state(d,4)).canApply);
      await apply(d,4,403);
      assert.equal(everything(),before);
    } finally {sql(restore);}
    assert((await state(d,4)).canApply);
  }
  const race=await approved(9217,[team]);
  sql('update teams set active=false where id=802');
  let retry;
  try {
    const before=business();
    await Promise.all([apply(race,0,409),apply(race,0,409)]);
    retry=await get(race.entry.id);
    assert.equal(retry.issues.length,1);
    assert.equal(retry.issues[0].code,'DESTINATION_INACTIVE');
    assert.equal(sql("select count(*) from audit_logs where action='PERSONNEL_CHANGE_APPLY_BLOCKED' and entity_type='PersonnelChange' and entity_id="+race.entry.id),'1');
    assert.equal(business(),before);
  } finally {sql('update teams set active=true where id=802');}
  const result=await verifyApplied(retry,0,[801,802,'EMPLOYEE'],
    ()=>Promise.all([apply(retry),apply(race,0,409)]));
  assert(result.issues.every(i=>i.state==='RESOLVED'));
  console.log('PASS revoked scope and grant, concurrent issue, retry and stale replay');
  return d;
}

async function scheduling(){
  sql(`begin;
    update employee_assignments set team_id=802 where employee_id=9206 and provenance='LIFE03';
    insert into manager_assignments(manager_id,team_id,management_level,effective_from)
      values(9206,802,'TEAM_MANAGER',current_date+2);
    commit;`);
  const appointment=await approved(9206,[{...team,teamId:801}]);
  await blocked(appointment,'APPOINTMENT_CONFLICT');
  const target='805/teams/815';
  const d=await approved(9219,[{...move,departmentId:805,teamId:815}]);
  const dependency=await check(target);
  assert(!dependency.allowed&&dependency.approvedChanges>0);
  await verifyApplied(d,0,[805,815,'EMPLOYEE'],async()=>{
    const [,status]=await Promise.all([apply(d),deactivate(target,dependency.revision)]);
    assert.equal(status,409);
  });
  const after=await check(target);
  assert(after.active&&!after.allowed);
  assert.equal(after.approvedChanges,dependency.approvedChanges-1);
  console.log('PASS preserved future appointment and concurrent Apply vs deactivation');
}

async function offices(){
  const manager=id=>sql('select effective_to is null from manager_assignments where manager_id='+id);
  const keep=await approved(9002,[team]);
  const terms=digest(['manager_assignments']);
  await verifyApplied(keep,0,[801,802,'DEPARTMENT_MANAGER'],()=>apply(keep));
  assert.equal(digest(['manager_assignments']),terms);
  const end=await approved(9001,[team]);
  assert.equal(manager(9001),'t');
  await verifyApplied(end,0,[801,802,'TEAM_MANAGER'],()=>apply(end));
  assert.equal(sql('select effective_to=current_date from manager_assignments where manager_id=9001'),'t');
  assert.equal(sql('select count(*) from manager_assignments where manager_id=9001'),'1');
  const protectedPlan=await approved(9004,[{...move,departmentId:801,teamId:801}],0);
  const existing=business();
  assert((await state(protectedPlan)).confirmHrManagerEnd);
  assert(!(await state(protectedPlan,4)).canApply);
  await apply(protectedPlan,4,403,{confirmHrManagerEnd:true});
  assert.equal(business(),existing);
  const needsConfirmation=await blocked(protectedPlan,'HR_CONFIRMATION_REQUIRED');
  const independent=()=>sql("select md5(string_agg(to_jsonb(g)::text,',' order by g.id)) from account_roles g where hr_appointment_id is null");
  const roles=independent();
  const version=()=>Number(sql('select token_version from user_accounts where employee_id=9004'));
  const old=version();
  await verifyApplied(needsConfirmation,0,[801,801,'DEPARTMENT_MANAGER'],
    ()=>apply(needsConfirmation,0,200,{confirmHrManagerEnd:true}));
  assert.equal(independent(),roles);
  assert.equal(version(),old+1);
  assert.equal(sql(`select count(*) from manager_assignments m join account_roles g on g.hr_appointment_id=m.id
    join roles r on r.id=g.role_id where m.manager_id=9004 and m.effective_to=current_date
    and g.valid_to=current_date::timestamptz and g.revoked_by_id is not null and r.code='HR_MANAGER'`),'1');
  await request(tokens.get(4),'/auth/me',401);
  console.log('PASS compatible term, vacancy, protected HR end, grant, independent roles and sessions');
}

// Inspect existing proposals only. Never create issues or submit changes from this probe.
async function readOnly(){
  tokens.set(3,await login(3));
  const before=everything();
  const id=Number(sql("select id from workflow_requests where status='APPROVED' and target_employee_id=9202"));
  assert(Number.isSafeInteger(id)&&id>0);
  for(const [key,status] of [[id,'DUE'],[59006,'SCHEDULED']]){
    const d=await get(key);
    const result=await state(d);
    assert.equal(result.businessDate,day());
    assert.equal(result.state,status);
    assert.equal(result.approvalEvidenceComplete,key!==59006);
    assert.equal(result.receipt,null);
    const url='/'+key+'/application-status?version=';
    await http(3,url+d.version,null,403);
    await http(0,url+(d.version+1),null,409);
    await http(0,'/'+key+'/application-status',null,400);
    await request(null,'/personnel-changes'+url+d.version,401);
  }
  await http(2,'/59006/application-status?version='+(await get(59006)).version,null,404);
  await http(0,'/59003/application-status?version='+(await get(59003)).version,null,404);
  assert.equal(everything(),before);
  console.log('PASS due, scheduled, hidden, stale, draft excluded, no GET effects');
}

async function main(){
  await setup();
  if(process.argv.includes('--preflight'))return readOnly();
  if(process.argv.includes('--scheduling'))return scheduling();
  await basic();
  await conflicts();
  await scheduling();
  await reservation();
  const historical=await revalidation();
  await offices();
  assert((await state(historical)).approvalEvidenceComplete);
  await verifyApplied(historical,0,[801,802,'EMPLOYEE'],()=>apply(historical));
  console.log('PASS historical decision after HR Head termination');
}
if(require.main===module)main().catch(error=>{console.error(error.stack);process.exitCode=1});
