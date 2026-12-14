const fs=require('node:fs'),assert=require('node:assert/strict'),cp=require('node:child_process');
const lab=process.env.LIFE01_LAB, base='/personnel-changes';
function sql(body){
 const guard=`set time zone 'Asia/Ho_Chi_Minh'; do $$ begin if current_database()<>'life01' or current_user<>'lifelab' or inet_server_port() is distinct from 55451
 or inet_server_addr() is distinct from inet '127.0.0.1' or not exists(select from user_accounts where account_type='SYSTEM_OWNER' and username='lifefixture')
 or not exists(select from employees where id=9003 and company_email='actor3@example.test')
 or not exists(select from roles where code='LAB_WF_HEAD')
 or not exists(select from flyway_schema_history where version='37.3' and success and checksum=836534639)
 or (select count(*) from employees where company_email like 'actor%@example.test')<>12
 then raise exception 'Wrong fixture';end if;end $$;`;
 const result=cp.spawnSync(process.env.LIFE01_PSQL||'D:/PostgreSQL/18/bin/psql.exe',
 ['-X','-qAt','-w','-h','127.0.0.1','-p','55451','-U','lifelab','-d','life01','-v','ON_ERROR_STOP=1'],
 {input:guard+'\n'+body,encoding:'utf8',windowsHide:true,env:{...process.env,PGPASSWORD:fs.readFileSync(lab+'/lab.secret','utf8')}});
 if(result.status!==0)throw Error('Fixture SQL failed '+result.stderr.split('\n')[0]);
 return result.stdout.trim()
}
async function request(token,path,status=200,data,method=data?'POST':'GET'){
 const res=await fetch('http://127.0.0.1:18091/api'+path,{method,redirect:'error',headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},body:data?JSON.stringify(data):undefined});
 if(status===null)return res.status;
 if(Array.isArray(status) ? !status.includes(res.status) : res.status!==status)throw Error(method+' '+path+' expected '+status+' got '+res.status);
 if(status!==200&&status!==201)return;
 const body=await res.json();
 if(path!='/auth/login')assert(!/cccd|passwordHash|personalEmail|salary|phone|evidenceAsset|routingSnapshot/i.test(JSON.stringify(body)));
 return body
}
async function login(n){
 return (await request(null,'/auth/login',200,{username:n?'actor'+n+'@example.test':'lifefixture',password:'A!9'+fs.readFileSync(lab+'/bootstrap.secret','utf8')})).accessToken
}

const tokens=new Map();
const http=(n,url,body,status=200,method)=>request(tokens.get(n),base+url,status,body,method);
const team={type:'TEAM_TRANSFER',departmentId:801,teamId:802},move={type:'DEPARTMENT_TRANSFER',departmentId:802,teamId:804};
const promote={type:'PROMOTION',level:'TEAM_MANAGER'},high={type:'PROMOTION',level:'DEPARTMENT_MANAGER'};
const get=id=>http(0,'/'+id);
const actions=async(n,id)=>http(n,'/'+id+'/workflow?version='+(await get(id)).version);
const cmd=(n,id,action,data,status)=>http(n,'/'+id+'/'+action,data,status);
const decision=({taskId,taskVersion,step,version},reason)=>({taskId,taskVersion,step,version,reason});
const inbox=(n,search='',expected=200)=>http(n,'/my-tasks?size=1&search='+encodeURIComponent(search),null,expected);
const submit=(d,n=7,status)=>cmd(n,d.entry.id,'submit',{version:d.version},status);
const cancel=(id,version,n=7,status)=>cmd(n,id,'cancel',{version,reason:'Synthetic cancellation'},status);
const num=(id,table)=>{assert(Number.isSafeInteger(id));return Number(sql('select count(*) from '+table+' where request_id='+id))};
async function draft(list=[team],employee=9003,n=7,date) {
 const options=await http(n,'/options?search=ACTOR-'+(employee-9000));
 const source=options.candidates.find(c=>c.employee.employeeId===employee).source;
 return http(n,'',{employeeId:employee,fromAssignmentId:source.id,actions:list,
   proposedEffectiveDate:date??options.businessDate,reason:'Synthetic workflow test'},201);
}
function snapshot(){
 const tables=['employees','employee_assignments','manager_assignments','employee_status_periods','user_accounts',
 'contracts','compensation_assignments','account_roles','role_permissions','management_level_permissions',
 'permissions','roles','teams','departments','organization_settings','workflow_applications'];
 return sql(tables.map(t=>"select '"+t+"',count(*),md5(coalesce(string_agg(to_jsonb(x)::text,'|' order by to_jsonb(x)::text),'')) from "+t+" x;").join('\n'));
}
async function main(){
 sql("select 1");
 for(const n of [0,2,3,4,5,7,12])tokens.set(n,await login(n));
 const original=snapshot();
 const d=await draft([team],9101),id=d.entry.id;
 await submit(d,0,403);
 for(const extra of [{approverId:1},{classification:'MINOR'}])await cmd(7,id,'submit',{version:d.version,...extra},400);
 await cmd(7,id,'submit',{version:d.version+1},409);
 await cmd(7,id,'cancel',{version:d.version,reason:'  '},400);
 await cancel(id,d.version,0,403);
 assert.equal((await actions(7,id)).canSubmit,true);
 const first=await submit(d);
 assert.equal(first.status,'PENDING');await submit(d,7,409);
 await http(7,'/'+id,{employeeId:9101,fromAssignmentId:d.source.id,actions:[team],reason:'Synthetic',
    proposedEffectiveDate:d.entry.proposedEffectiveDate,version:first.version},409,'PATCH');
 const t=await actions(5,id);
 assert(t.canDecide && t.step===1 && t.route==='MINOR');
 assert.equal((await actions(4,id)).taskId,t.taskId);
 for(const n of [0,7,12]){
  await cmd(n,id,'approve',decision(t),403);
  assert.equal((await inbox(n,d.entry.code)).total,0);
 }
 await inbox(3,'',403); await inbox(2,'',403);
 for(const n of [4,5]){
  const q=await inbox(n,d.entry.code);
  assert.equal(q.total,1);assert.equal(q.items[0].taskId,t.taskId);assert.equal(q.items[0].version,t.version);
 }
 await cmd(5,id,'reject',decision(t,' '),400);
 for(const key of ['step','taskVersion','taskId','version'])await cmd(5,id,'approve',{...decision(t),[key]:t[key]+1},409);
 const race=await Promise.all([4,5].map(n=>cmd(n,id,'approve',decision(t),null)));
 assert.deepEqual(race.sort(),[200,409]);
 assert.equal((await get(id)).entry.status,'APPROVED');
 assert.equal(num(id,'approval_tasks'),1);assert.equal(num(id,'approval_decisions'),1);
 await cmd(4,id,'approve',decision(t),409);await cancel(id,(await get(id)).version,7,409);
 assert.equal((await inbox(5,d.entry.code)).total,0);
 console.log('PASS minor, own submit, frozen plan, stale step/version, queue, concurrent candidates and replay');
 for(const [list,target] of [[[move],9102],[[move,promote],9103],[[high],9001]]){
  const r=await draft(list,target),key=r.entry.id;
  await submit(r);
  const hr=await actions(4,key);assert.equal(hr.stepCode,'MAJOR_HR');assert(hr.canDecide);
  assert.equal(num(key,'approval_tasks'),1);
  for(const n of [5,12]){
   assert.equal((await inbox(n,r.entry.code)).total,0);
   await cmd(n,key,'approve',decision(hr),403);
  }
  assert.equal((await cmd(4,key,'approve',decision(hr))).status,'PENDING');
  const ceo=await actions(12,key);
  assert(ceo.canDecide && ceo.step===2 && ceo.stepCode==='MAJOR_CEO');
  await cmd(4,key,'approve',decision(hr),409);await cmd(4,key,'approve',decision(ceo),403);
  assert.equal((await cmd(12,key,'approve',decision(ceo))).status,'APPROVED');
  const result=await get(key);
  assert.equal(result.entry.effectiveDate,r.entry.proposedEffectiveDate);
  assert.deepEqual(result.steps.map(x=>x.decision),['APPROVE','APPROVE']);
  assert.equal(result.entry.appliedAt,null);assert.equal(num(key,'workflow_applications'),0);
  assert.equal(sql("select count(*) from approval_decisions where request_id="+key+" and authority_source='ROLE' and role_grant_id is not null and authorization_snapshot->'authority'->>'permission' is not null"),'2');
 }
 console.log('PASS Major transfer, combined, level change, no CEO or HR Specialist shortcut');
 for(const [list,employee,creator] of [[[move],9104,4],[[team],9105,4],[[{type:'DEPARTMENT_TRANSFER',departmentId:801,teamId:801}],9004,0]]){
  const r=await draft(list,employee,creator),key=r.entry.id;
  await submit(r,creator);
  const t=await actions(12,key);assert(t.canDecide && t.stepCode==='CEO_ESCALATION');
  await cmd(4,key,'approve',decision(t),403);
  assert.equal((await cmd(12,key,'approve',decision(t))).status,'APPROVED');
  assert.equal(num(key,'approval_decisions'),1);assert.equal(num(key,'approval_tasks'),1);
  assert.equal(sql("select routing_snapshot->>'reason' from workflow_requests where id="+key),'HR_HEAD_REQUESTER_OR_TARGET');
  if(employee===9004)assert.equal(sql("select count(*) from approval_decisions where request_id="+key+" and protected_permission_id is not null"),'1');
 }
 for(const [employee,creator] of [[9005,7],[9106,5]]){
  const r=await draft([team],employee,creator),key=r.entry.id;
  await submit(r,creator);
  const hr=await actions(4,key);
  await cmd(5,key,'reject',decision(hr,'Synthetic self'),403);
  await cmd(4,key,'approve',decision(hr));
 }
 console.log('PASS CEO exception for requester or target, protected evidence and employee/requester anti-self');
 for(const [list,step] of [[[team],1],[[move],1],[[move],2]]){
  const r=await draft(list),key=r.entry.id;
  await submit(r);
  if(step===2)await cmd(4,key,'approve',decision(await actions(4,key)));
  const actor=step===1?4:12;
  const t=await actions(actor,key);
  assert.equal((await cmd(actor,key,'reject',decision(t,'Synthetic refusal'))).status,'REJECTED');
  assert.equal(num(key,'approval_tasks'),step);
  assert.equal(num(key,'approval_decisions'),step);
  assert.equal((await get(key)).steps.at(-1).reason,'Synthetic refusal');
  await cancel(key,(await get(key)).version,7,409);
 }
 for(const at of [0,1,2]){
  const r=await draft([move]),key=r.entry.id;
  if(at>0)await submit(r);
  if(at===2)await cmd(4,key,'approve',decision(await actions(4,key)));
  const v=(await get(key)).version;
  assert.equal((await cancel(key,v)).status,'CANCELLED');
  await cancel(key,v,7,409);
  const after=await get(key);
  assert.equal(after.steps.length,at);
  if(at>0)assert.equal(after.steps.at(-1).status,'CANCELLED');
  if(at===2)assert.equal(after.steps[0].decision,'APPROVE');
  assert.equal(num(key,'approval_decisions'),at===2?1:0);
  assert.equal((await inbox(12,r.entry.code)).total,0);
 }
 const mixed=await draft([promote],9107),key=mixed.entry.id;
 await submit(mixed);
 const pending=await actions(5,key);
 const both=await Promise.all([cancel(key,pending.version,7,null),cmd(5,key,'approve',decision(pending),null)]);
 assert.deepEqual(both.sort(),[200,409]);
 const outcome=await get(key);
 assert(['CANCELLED','APPROVED'].includes(outcome.entry.status));
 assert.equal(num(key,'approval_decisions'),outcome.entry.status==='APPROVED'?1:0);
 assert.equal(sql("select count(*) from audit_logs where entity_type='PersonnelChange' and entity_id="+key),'3');
 console.log('PASS reject at each step, cancellation including intermediate HR, approval/cancellation race');
 assert.equal(snapshot(),original);
 console.log('PASS preserved HR data, roles, accounts, contracts, compensation and no application');

 // Change eligibility only on the synthetic lab and restore each value before the next case.
 async function changed(update,restore,probe){
  sql(update);
  try{await probe()}finally{sql(restore)}
 }
 const role=(code,active)=>"update roles set active="+active+" where code='"+code+"'";
 const term=(employee,expiry)=>'update employee_assignments set effective_to='+expiry+' where employee_id='+employee+" and effective_from='2020-01-01'";
 const appointment=expiry=>'update manager_assignments set effective_to='+expiry+' where manager_id=9004';
 const grant=expiry=>"update account_roles set valid_to="+expiry+" where hr_appointment_id is not null";
 const lock=status=>"update user_accounts set status='"+status+"' where employee_id=9004";
 const protectedPlan=await draft([{type:'DEPARTMENT_TRANSFER',departmentId:801,teamId:801}],9004,0);
 const swap=(from,to)=>"update role_permissions set permission_id=(select id from permissions where code='"+to+"') "+
   "where role_id=(select id from roles where code='LAB_WF_CEO') and permission_id=(select id from permissions where code='"+from+"')";
 // CEO still has read, protected read and the decision grant, but lacks the independent protected write.
 await changed(swap('employee.update_protected','workflow.view'),swap('workflow.view','employee.update_protected'),async()=>{
   await http(12,'/'+protectedPlan.entry.id);
   await submit(protectedPlan,0,409);
   assert.equal(num(protectedPlan.entry.id,'approval_tasks'),0);
 });
 await changed("update roles set default_scope='TEAM' where code='LAB_WF_CEO'",
  "update roles set default_scope='ORGANIZATION' where code='LAB_WF_CEO'",async()=>{
    await submit(protectedPlan,0,409);
    assert.equal(num(protectedPlan.entry.id,'approval_tasks'),0);
  });
 const missing=await draft([move]);
 for(const [change,restore] of [[role('LAB_WF_HEAD',false),role('LAB_WF_HEAD',true)],
   [lock('LOCKED'),lock('ACTIVE')],[appointment('current_date'),appointment('null')],
   [grant('clock_timestamp()'),grant('null')],[term(9012,'current_date'),term(9012,'null')]]){
  await changed(change,restore,async()=>{
   await submit(missing,7,409);assert.equal(num(missing.entry.id,'approval_tasks'),0);
   assert.equal((await get(missing.entry.id)).entry.status,'DRAFT');
  });
 }
 const scoped=await draft([team],9003,2);
 await changed("update roles set default_scope='TEAM' where code='LAB_WF_DEPT'",
  "update roles set default_scope='DEPARTMENT' where code='LAB_WF_DEPT'",async()=>await submit(scoped,2,403));
 console.log('PASS insufficient scope, missing HR grant or appointment, locked HR, missing effective CEO, no fake task');
 for(const [change,restore,expected] of [
   [role('LAB_WF_HEAD',false),role('LAB_WF_HEAD',true),'AUTHORITY_CHANGED'],
   [grant('clock_timestamp()'),grant('null'),'AUTHORITY_CHANGED'],
   [term(9003,'current_date'),term(9003,'null'),'SOURCE_CHANGED']]){
  const r=await draft([move]),key=r.entry.id;await submit(r);
  const pinned=await actions(4,key);
  await changed(change,restore,async()=>{
   assert.equal((await inbox(4,r.entry.code)).total,0);
   await cmd(4,key,'approve',decision(pinned),409);
   const blocked=await get(key);
   assert.equal(blocked.entry.status,'PENDING');assert.equal(blocked.issues[0].code,expected);
   assert.equal(num(key,'approval_decisions'),0);
   await cancel(key,blocked.version);
  });
 }
 assert.equal(snapshot(),original);
 console.log('PASS lost authority and changed source, blocking issues, no stale task exposure or reassignment');
 // A separate historical fixture models a request submitted yesterday. Do not edit a submitted plan.
 const previous=await draft([move]);
 await submit(previous);
 const former=previous.entry.id;
 assert(Number.isSafeInteger(former));
 const historical=Number(sql(`
  begin;
  insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason,created_at)
   select 'PC-YESTERDAY-'||id,'PERSONNEL_CHANGE',requester_id,target_employee_id,reason,now()-interval '1 day'
    from workflow_requests where id=${former} returning id as historic_id
  \\gset
  insert into personnel_change_actions(request_id,target_employee_id,sequence_no,action_type,new_department_id,new_team_id)
   select :historic_id,target_employee_id,sequence_no,action_type,new_department_id,new_team_id
    from personnel_change_actions where request_id=${former} returning id as action_id
  \\gset
  insert into personnel_change_requests(request_id,target_employee_id,from_assignment_id,old_department_id,old_team_id,
    old_position_id,old_management_level,proposed_effective_date,primary_action_id)
   select :historic_id,target_employee_id,from_assignment_id,old_department_id,old_team_id,old_position_id,old_management_level,
    current_date-1,:action_id from personnel_change_requests where request_id=${former};
  insert into approval_tasks(request_id,step_no,step_code,required_permission_id,original_approver_id,assigned_to_id,
     routing_business_date,assigned_at,status)
   select :historic_id,step_no,step_code,required_permission_id,original_approver_id,assigned_to_id,current_date-1,
    now()-interval '1 day','PENDING' from approval_tasks where request_id=${former};
  update workflow_requests h set status='PENDING',submitted_at=now()-interval '1 day',current_step_no=1,
    routing_snapshot=jsonb_set(w.routing_snapshot,'{proposedDate}',to_jsonb(current_date-1)),version=h.version+1
    from workflow_requests w where w.id=${former} and h.id=:historic_id;
  commit;
  select :historic_id;`));
 assert(Number.isSafeInteger(historical) && historical>0);
 const yesterday=await get(historical);
 assert.equal((await inbox(4,yesterday.entry.code)).total,0);
 assert.equal((await actions(4,historical)).canDecide,false);
 const oldTask=Number(sql('select id from approval_tasks where request_id='+historical));
 await cmd(4,historical,'approve',{taskId:oldTask,step:1,taskVersion:0,version:yesterday.version},409);
 const expired=await get(historical);
 assert.equal(expired.issues[0].code,'DATE_PASSED');assert.equal(expired.steps[0].decision,null);
 assert.equal(expired.entry.proposedEffectiveDate,yesterday.entry.proposedEffectiveDate);
 await cancel(historical,expired.version);
 await cancel(former,(await get(former)).version);
 const revoked=await draft([move]);
 await submit(revoked);
 const k=revoked.entry.id;
 await cmd(4,k,'approve',decision(await actions(4,k)));
 const task=await actions(12,k);
 await changed(term(9012,'current_date'),term(9012,'null'),async()=>{
   assert.equal((await inbox(12,revoked.entry.code)).total,0);
   await cmd(12,k,'reject',decision(task,'Synthetic invalid CEO'),409);
   const blocked=await get(k);
   assert.equal(blocked.issues[0].code,'AUTHORITY_CHANGED');
   assert.equal(blocked.steps[0].decision,'APPROVE');
   assert.equal(blocked.steps[1].decision,null);
   await cancel(k,blocked.version);
 });
 assert.equal(snapshot(),original);
 console.log('PASS past proposed date, CEO term loss at step two, retained decision and cancellation');
 const lost=await draft([move]),lostId=lost.entry.id;
 await submit(lost);
 await cmd(4,lostId,'approve',decision(await actions(4,lostId)));
 const prior=await actions(12,lostId);
 await changed(role('LAB_WF_CEO',false),role('LAB_WF_CEO',true),async()=>{
   await inbox(12,lost.entry.code,403);
   await http(12,'/'+lostId,null,403);
   await cmd(12,lostId,'approve',decision(prior),403);
   const result=await get(lostId);
   assert.equal(result.issues[0].code,'AUTHORITY_CHANGED');
   assert.equal(num(lostId,'approval_decisions'),1);
   await cancel(lostId,result.version);
 });
 assert.equal(snapshot(),original);
 console.log('PASS revoked read and decision rights, issue without target disclosure, protected write required');
}
module.exports={sql,login,tokens,draft,cmd,actions,decision,submit,move,team,get,http,request,promote};
if(require.main===module)main().catch(e=>{console.error(e.stack);process.exitCode=1});
