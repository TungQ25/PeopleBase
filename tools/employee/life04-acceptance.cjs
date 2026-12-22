// Disposable V58 loopback lab only. Run after LIFE-04 Java and Chrome cases, before any other office changes.
const assert=require('node:assert/strict');
const {sql,login,request}=require('./life02-acceptance.cjs');
const base='/temporary-inactive-requests',token=new Map();
const call=(n,path,status=200,data,method)=>request(token.get(n),base+path,status,data,method);
const day=()=>sql('select current_date');
const later=n=>sql('select current_date+'+n);
const draft=(employeeId,startDate=day(),endDate=later(4))=>({employeeId,startDate,endDate,reason:'Synthetic absence'});
const create=(employee,n=0,start,end)=>call(n,'',201,draft(employee,start,end));
const get=(id,n=0)=>call(n,'/'+id);
const actions=(n,d)=>call(n,'/'+d.id+'/actions?version='+d.version);
const cmd=async(n,d,key,expected=200,extra={})=>{
  const task=['approve','reject','reroute'].includes(key)?await actions(n,d):{};
  const {taskId,taskVersion}=task;
  return call(n,'/'+d.id+'/'+key,expected,{version:d.version,reason:'Synthetic '+key,confirmed:true,taskId,taskVersion,...extra});
};
async function approve(d,manager,hr,author=0) {
  const m=await cmd(author,d,'submit');
  const h=await cmd(manager,m,'approve');
  const a=await cmd(hr,h,'approve');
  assert.equal(a.status,'APPROVED');
  assert.equal((await get(a.id)).history.appliedAt,null);
  return a;
}
function digest(tables) {
  return sql(tables.map(t=>"select '"+t+"',md5(coalesce(string_agg(to_jsonb(t)::text,',' order by to_jsonb(t)::text),'')) from "+t+" t;").join('\n'));
}
const fixed=['employee_assignments','manager_assignments','account_roles','permissions','role_permissions',
 'management_level_permissions','contracts','compensation_assignments','leave_workflow_slots','attendance_results',
 'overtime_request_details','payroll_items','employee_history'];
const live=['employees','employee_status_periods','workflow_applications','user_accounts'];
const stable=()=>digest([...fixed,...live,'approval_decisions','approval_routing_events','workflow_issues','audit_logs','workflow_requests']);
const owner=0;
async function validation() {
  const data=draft(9102);
  const prior=stable();
  for(const bad of [{reason:'  '},{startDate:later(-1)},{endDate:null},{endDate:later(-1)},
    {endDate:''},{force:true},{evidenceAssetId:3},{employeeId:9012},{employeeId:9009}]){
    await call(owner,'',[400,403,409,422],{...data,...bad});
  }
  await call(7,'',403,data);
  await call(1,'',403,draft(9004));
  await call(1,'',403,draft(9008));
  assert.equal(stable(),prior);
  const d=await create(9102,5);
  await call(4,'/'+d.id,403,{...data,version:d.version},'PATCH');
  const e=await call(5,'/'+d.id,200,{...data,version:d.version,reason:'Updated reason'},'PATCH');
  await call(5,'/'+d.id,409,{...data,version:d.version},'PATCH');
  const m=await cmd(5,e,'submit');
  await cmd(5,m,'approve',403);
  const h=await cmd(1,m,'approve');
  await cmd(5,h,'approve',403);
  assert(!(await call(5,'/my-tasks')).items.some(x=>x.id===d.id));
  assert.equal((await cmd(4,h,'reject')).status,'REJECTED');
  const p=await cmd(0,await create(9102),'submit');
  assert.equal((await cmd(0,p,'cancel')).status,'CANCELLED');
  assert.equal((await cmd(0,await create(9102),'cancel')).status,'CANCELLED');
  console.log('PASS validation, scoped edits, stale, anti-self, HR reject and author cancellation');
}
async function reservation(){
  const first=await create(9102,0,later(2),later(8));
  const second=await create(9102,0,later(3),later(5));
  const pending=[];
  for(const d of [first,second]) pending.push(await cmd(1,await cmd(0,d,'submit'),'approve'));
  const results=await Promise.all(pending.map(d=>cmd(5,d,'approve',null)));
  assert.deepEqual([...results].sort(),[200,409]);
  const winner=(await get(pending[results.indexOf(200)].id)).entry;
  assert.equal(winner.phase,'UPCOMING');
  const before=stable();
  await cmd(0,winner,'apply',409);
  await cmd(0,winner,'recover',409);
  await call(0,'',409,draft(9102,later(3),later(4)));
  assert.equal(stable(),before);
  console.log('PASS overlapping HR decisions, future hold, no early start or cancellation');
}
async function personnelReservations(){
  const pc=require('./life02-acceptance.cjs');
  for (const [actor,value] of token) pc.tokens.set(actor,value);
  const date=later(4);
  for(const target of [9102,9110]){
    const proposal=await pc.draft([pc.team],target,7,date);
    const id=proposal.entry.id;
    await pc.submit(proposal);
    const task=await pc.actions(5,id);
    assert(task.canDecide);
    const before=digest([...fixed,...live]);
    await pc.cmd(5,id,'approve',pc.decision(task),target===9102?409:200);
    assert.equal((await pc.get(id)).entry.status,target===9102?'PENDING':'APPROVED');
    if(target===9110)await call(0,'',409,draft(target,date,date));
    assert.equal(digest([...fixed,...live]),before);
  }
  console.log('PASS reciprocal reservation with Personnel Change, independent of approval order');
}
async function reassign(){
  const d=await create(9103);
  const p=await cmd(0,d,'submit');
  const original=await actions(1,p);
  assert(original.actions.includes('approve'));
  const revoke="update roles set active=false where code in ('LAB_TI_TEAM','LAB_TI_DEPT')";
  const restore="update roles set active=true where code in ('LAB_TI_TEAM','LAB_TI_DEPT')";
  try {
    sql(revoke);
    const prior=digest(live);
    await call(1,'/'+p.id+'/approve',409,{version:p.version,taskId:original.taskId,taskVersion:original.taskVersion,confirmed:true,reason:'Revoked'});
    const issue=await get(p.id);
    assert(issue.entry.blocked);
    assert.equal(prior,digest(live));
    sql("update roles set active=true where code='LAB_TI_DEPT'");
    await cmd(0,issue.entry,'reroute',403);
    const revised=await cmd(4,issue.entry,'reroute');
    const updated=await get(p.id);
    assert.equal(updated.history.routing.length,2);
    assert(!updated.entry.blocked);
    assert(updated.history.issues.every(i=>i.state==='RESOLVED'));
    const h=await cmd(2,revised,'approve');
    const approved=await cmd(5,h,'approve');
    assert((await actions(0,approved)).evidenceComplete);
  } finally {sql(restore);}
  console.log('PASS lost authority, audited reroute M1 to M2, HR final');
}
async function applyOnce(d,employee,operator){
  const unchanged=digest([...fixed,'approval_decisions','approval_routing_events']);
  const sessions=()=>Number(sql('select token_version from user_accounts where employee_id='+employee));
  const version=sessions();
  assert((await actions(operator,d)).actions.includes('apply'));
  await cmd(operator,d,'apply',400,{confirmed:false});
  await cmd(operator,d,'apply',400,{version:null});
  const attempts=await Promise.all([cmd(operator,d,'apply',null),cmd(operator,d,'apply',null)]);
  assert.deepEqual(attempts.sort(),[200,409]);
  const result=await get(d.id);
  assert.equal(result.entry.phase,'ACTIVE');
  assert.equal(result.entry.employee.employeeStatus,'TEMPORARILY_INACTIVE');
  assert.equal(result.entry.status,'APPROVED');
  assert.equal(sessions(),version+1);
  assert.equal(sql(`select count(*) from workflow_applications a join employee_status_periods p on p.source_request_id=a.request_id
    join audit_logs l on l.entity_id=a.request_id and l.entity_type='TemporaryInactive' and l.action='TEMPORARY_INACTIVE_STARTED'
    where a.request_id=${d.id} and p.employee_id=${employee} and p.status='TEMPORARILY_INACTIVE'
      and p.effective_from=current_date and a.business_date=current_date and l.actor_id=a.actor_id`),'1');
  assert.equal(digest([...fixed,'approval_decisions','approval_routing_events']),unchanged);
  const once=stable();
  await cmd(0,result.entry,'apply',409);
  await cmd(0,result.entry,'early-return',409);
  await cmd(0,result.entry,'recover',409);
  assert.equal(stable(),once);
}
async function restricted(n,id){
  await request(token.get(n),'/auth/me',401);
  const u=await login(n);
  const a=await request(u,'/auth/me');
  assert.equal(a.status,'ACTIVE');
  assert.deepEqual(a.roles,[]);
  assert.deepEqual(a.grants.map(g=>g.permission),['employee.view_self']);
  for(const path of ['/employees/me',base+'/me',base+'/'+id+'/history','/employees/'+(9000+n)+'/temporary-inactive-periods'])
    assert.equal(await request(u,path,null),200);
  assert.equal((await request(u,base+'/'+id)).history.routing.length,0);
  for(const path of ['/employees','/personnel-changes',base+'/my-tasks','/attendance','/leave-requests','/overtime-requests','/accounts'])
    assert.equal(await request(u,path,null),403);
  assert.equal(await request(u,'/resignation-requests/me',null),200);
  for(const path of ['/resignation-requests','/resignation-requests/my-tasks','/resignation-requests/candidates'])
    assert.equal(await request(u,path,null),403);
  await request(u,'/resignation-requests',403,{employeeId:9000+n,proposedLwd:sql('select current_date'),reason:'Synthetic'});
  await request(u,base,403,draft(9000+n));
  await request(u,'/employees/me',403,{},'PATCH');
  assert.equal(await request(u,base+'/9999999',null),404);
  token.set(n,u);
}
async function offices(){
  const d=await create(9007,7);
  const approved=await approve(d,2,5,7);
  await cmd(7,approved,'apply',403);
  await cmd(5,approved,'apply',403);
  await applyOnce(approved,9007,4);
  await restricted(7,d.id);
  const team=await approve(await create(9001),2,5);
  await applyOnce(team,9001,0);
  await restricted(1,team.id);
  const fallback=await cmd(0,await create(9104),'submit');
  const moved=await get(fallback.id);
  assert.equal(moved.entry.step,'TI_MANAGER');
  assert(moved.history.routing[0].originalActor!==moved.history.routing[0].assignedActor);
  assert((await actions(2,fallback)).actions.includes('approve'));
  const head=await approve(await create(9004),12,5);
  await cmd(4,head,'apply',403);
  await applyOnce(head,9004,0);
  await restricted(4,head.id);
  assert.equal(sql("select count(*) from account_roles g join manager_assignments m on m.id=g.hr_appointment_id where m.manager_id=9004 and m.effective_to is null and g.valid_to is null"),'1');
  console.log('PASS SELF, HR operator, live sessions, parallel Apply and replay, unavailable incumbent, protected HR Head and grant');
}
async function main(){
  assert.equal(sql("select count(*) from flyway_schema_history where version='58' and success and checksum=1461480022"),'1');
  assert.equal(sql("select count(*) from roles where code like 'LAB_TI_%'"),'6');
  const v59=sql("select count(*) from flyway_schema_history where version='59' and success and checksum=555826389")==='1';
  assert.equal(sql('select count(*) from permissions where active'),v59?'214':'205');
  assert.equal(sql("select count(*) from role_permissions p join roles r on r.id=p.role_id where r.code not like 'LAB_%'"),'29');
  assert.equal(sql("select count(*) from management_level_permissions"),'12');
  for (const n of [0,1,2,4,5,7,12])token.set(n,await login(n));
  await validation();
  await reservation();
  await personnelReservations();
  await reassign();
  await offices();
}
if(require.main===module)main().catch(e=>{console.error(e.stack);process.exitCode=1});
