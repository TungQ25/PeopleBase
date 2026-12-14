const fs=require('node:fs'),assert=require('node:assert/strict'),cp=require('node:child_process');
const lab=process.env.LIFE01_LAB, base='/personnel-changes';
function sql(body){
 const guard=`do $$ begin if current_database()<>'life01' or current_user<>'lifelab' or inet_server_port() is distinct from 55451
 or inet_server_addr() is distinct from inet '127.0.0.1' or not exists(select from user_accounts where account_type='SYSTEM_OWNER' and username='lifefixture')
 or not exists(select from employees where id=9003 and company_email='actor3@example.test')
 then raise exception 'Wrong fixture';end if;end $$;`;
 const result=cp.spawnSync(process.env.LIFE01_PSQL||'D:/PostgreSQL/18/bin/psql.exe',
 ['-X','-qAt','-w','-h','127.0.0.1','-p','55451','-U','lifelab','-d','life01','-v','ON_ERROR_STOP=1'],
 {input:guard+'\n'+body,encoding:'utf8',windowsHide:true,env:{...process.env,PGPASSWORD:fs.readFileSync(lab+'/lab.secret','utf8')}});
 if(result.status!==0)throw Error('Fixture SQL failed');
 return result.stdout.trim()
}
async function request(token,path,status=200,data,method=data?'POST':'GET'){
 const res=await fetch('http://127.0.0.1:18091/api'+path,{method,redirect:'error',headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},body:data?JSON.stringify(data):undefined});
 if(Array.isArray(status) ? !status.includes(res.status) : res.status!==status)throw Error(method+' '+path+' expected '+status+' got '+res.status);
 if(status!==200&&status!==201)return;
 const body=await res.json();
 if(path!='/auth/login')assert(!/cccd|passwordHash|personalEmail|salary|phone|evidenceAsset|routingSnapshot/i.test(JSON.stringify(body)));
 return body
}
async function login(n){
 return (await request(null,'/auth/login',200,{username:n?'actor'+n+'@example.test':'lifefixture',password:'A!9'+fs.readFileSync(lab+'/bootstrap.secret','utf8')})).accessToken
}
async function main(){
 assert.equal(sql("select count(*) from workflow_requests where request_code like 'PC-LAB-%'"),'4');
 const [owner,team,dept,org,none]=await Promise.all([0,1,2,7,3].map(login));
 await request(null,base,401);await request(none,base,403);
 for(const [t,count] of [[owner,4],[team,1],[dept,2],[org,3]]){
   const res=await request(t,base+'?search=PC-LAB-&size=1');assert.equal(res.counts.total,count);assert.equal(res.items.length,1);
   assert.equal((await request(t,base+'?search=PC-LAB-&page=1&size=1')).items.length,count>1?1:0);
 }
 console.log('PASS scoped totals, pages, same-grant, protected HR Head');
 for(const [token,key,count] of [[team,'59004',0],[team,'Actor8',0],[org,'PC-LAB-9004',0],[owner,'%25',0],[owner,'PC-LAB-9003',1]]){
   assert.equal((await request(token,base+'?search='+key)).counts.total,count)
 }
 assert.equal((await request(owner,base+'?search=PC-LAB-&kind=COMBINED&status=DRAFT')).counts.total,1);
 assert.equal((await request(owner,base+'?to=2000-01-01')).counts.total,0);
 await request(owner,base+'?from=2027-01-02&to=2027-01-01',400);
 await request(owner,base+'?size=101',400);
 await request(team,base+'/59008',404); await request(org,base+'/59004',404);
 await request(org,'/employees/9004/assignment-history',404);
 await request(team,'/employees/9008/assignment-history',404);
 const detail=await request(team,base+'/59003');
 assert.equal(detail.actions.length,2);assert.equal(detail.source.teamId,801);assert.equal(detail.proposed.teamId,804);
 assert.equal(detail.proposed.level,'TEAM_MANAGER');assert.equal(detail.current.id,detail.source.id);
 const issue=await request(owner,base+'/59006');assert.equal(issue.entry.blocked,true);assert.equal(issue.canEdit,false);
 assert.equal(issue.issues[0].code,'SOURCE_CHANGED');
 assert.equal((await request(dept,'/employees/9008/assignment-history')).appointments.length,1);
 assert.equal((await request(owner,'/employees/9003/assignment-history')).assignments.length,1);
 console.log('PASS search filters, source, proposed, assignment and appointment history, approved and blocking issue');
 await request(none,base+'/options',403);
 const draft={employeeId:9003,fromAssignmentId:detail.source.id,proposedEffectiveDate:detail.entry.proposedEffectiveDate,reason:'Synthetic',
 actions:[{type:'TEAM_TRANSFER',departmentId:801,teamId:802}]};
 await request(team,base,403,draft);
 await request(owner,base,400,{...draft,status:'APPLIED'});
 const workflow=sql("select exists(select from flyway_schema_history where version='37.3' and success)")==='t';
 await request(owner,base+'/59003/submit',workflow?400:[401,404,405],{});
 assert.equal(sql("select count(*) from approval_tasks where request_id=59003"),'0');
 assert.equal(sql("select status from workflow_requests where id=59003"),'DRAFT');
 const rejected=await request(owner,base+'/59008');
 assert.equal(rejected.steps[0].decision,'REJECT');assert(rejected.steps[0].actorId&&rejected.steps[0].decidedAt);
 const future=await request(owner,'/employees/9010/assignment-history');
 assert.equal(future.assignments.length,2);assert(future.assignments[0].from>future.businessDate);
 assert.equal((await request(dept,'/employees/9010/assignment-history')).assignments.length,1);
 const protectedReader=await login(5);
 const ceo=await request(owner,'/employees/9012/assignment-history');
 assert.equal(ceo.assignments[0].level,'CEO');
 await request(org,'/employees/9012/assignment-history',404);
 assert(!(await request(owner,base+'/options')).candidates.some(c=>c.employee.employeeId===9012));
 await request(owner,base,404,{...draft,employeeId:9012,fromAssignmentId:ceo.assignments[0].id});
 await request(owner,base,400,{...draft,actions:[{type:'PROMOTION',level:'CEO'}]});
 const hr=await request(protectedReader,base+'/59004');
 assert.equal(hr.entry.employee.employeeId,9004);
 assert(!(await request(protectedReader,base+'/options')).candidates.some(c=>c.employee.employeeId===9004));
 const hrDraft={...draft,employeeId:9004,fromAssignmentId:hr.source.id,
   actions:[{type:'DEPARTMENT_TRANSFER',departmentId:801,teamId:802}]};
 await request(protectedReader,base,404,hrDraft);
 const options=await request(dept,base+'/options');
 assert.deepEqual(options.destinations.map(u=>u.teamId).sort(),[801,802]);
 assert(options.candidates.every(c=>c.source.departmentId===801));
 assert(!options.candidates.some(c=>c.employee.employeeId===9009));
 await request(team,base+'/options',403);
 await request(dept,base,403,{...draft,actions:[{type:'DEPARTMENT_TRANSFER',departmentId:802,teamId:804}]});
 await request(owner,base,400,{...draft,evidenceAssetId:1});
 await request(owner,base,400,{...draft,reason:'  '});
 await request(owner,base,400,{...draft,actions:[]});
 await request(owner,base,400,{...draft,actions:[{type:'TEAM_TRANSFER',teamId:802,departmentId:801,level:'CEO'}]});
 await request(owner,base,400,{...draft,actions:[{type:'TEAM_TRANSFER',teamId:802,departmentId:801,positionId:801}]});
 await request(owner,base,400,{...draft,proposedEffectiveDate:'2020-01-01'});
 await request(owner,base,409,{...draft,fromAssignmentId:hr.source.id});
 const id=(await request(dept,base,201,draft)).entry.id;
 const created=await request(dept,base+'/'+id);
 assert(created.canEdit && created.entry.status==='DRAFT' && created.current.id===detail.source.id);
 assert.equal((await request(org,base+'/'+id)).canEdit,false);
 await request(owner,base+'/'+id,403,{...draft,version:created.version},'PATCH');
 await request(org,base+'/'+id,403,{...draft,version:created.version},'PATCH');
 await request(dept,base+'/'+id,400,draft,'PATCH');
 await request(org,base+'/options?requestId='+id,403);
 const revised=await request(dept,base+'/'+id,200,{...draft,version:created.version,actions:[{type:'PROMOTION',level:'TEAM_MANAGER'}]},'PATCH');
 assert(revised.version>created.version && revised.current.level==='EMPLOYEE' && revised.proposed.level==='TEAM_MANAGER');
 await request(dept,base+'/'+id,409,{...draft,version:created.version},'PATCH');
 await request(owner,base+'/59006',409,{...draft,employeeId:9006,fromAssignmentId:issue.source.id,version:issue.version},'PATCH');
 const combined=await request(org,base,201,{...draft,actions:[{type:'DEPARTMENT_TRANSFER',departmentId:802,teamId:804},
   {type:'PROMOTION',level:'TEAM_MANAGER'}]});
 assert.equal(combined.actions.length,2);assert.equal(combined.entry.kind,'COMBINED');
 const protectedPlan=await request(owner,base,201,hrDraft);
 assert.equal(protectedPlan.entry.status,'DRAFT');
 for(const key of [id,combined.entry.id,protectedPlan.entry.id]){
  assert(Number.isSafeInteger(key));
  assert.equal(sql('select count(*) from approval_tasks where request_id='+key),'0');
  assert.equal(sql('select count(*) from workflow_applications where request_id='+key),'0');
  assert.equal(sql('select count(*) from audit_logs where entity_type=\'PersonnelChange\' and entity_id='+key),key===id?'2':'1');
 }
 console.log('PASS history, scope, validation, author-only, partial grants, protected write, create/edit, audit, stale, combined');
 const directory=await request(owner,'/employees?size=20');
 assert(directory.total>=11);
 const leadership=await request(owner,'/organization/leadership');
 assert.equal(leadership.hrHead.manager.employeeId,9004);
 assert.equal(leadership.ceo.manager.employeeId,9012);
 console.log('PASS Employee Directory and Leadership regression, malformed and unauthorized actions');
}
main().catch(e=>{console.error(e.message,e.stack.split("\n").filter(x=>x.includes("at main")).join(""));process.exitCode=1});
