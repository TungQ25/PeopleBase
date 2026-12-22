// Synthetic EMP-03 lab only. No shared database or Development configuration.
const fs = require('node:fs'), cp = require('node:child_process'), crypto = require('node:crypto');
const lab = process.env.EMP03_LAB;
function check(ok, label) { if (!ok) throw Error(label); }
check(lab && require('node:path').isAbsolute(lab), 'Expected an isolated EMP03_LAB path');
const secret = name => fs.readFileSync(lab + '/' + name + '.secret', 'utf8');
const api = 'http://127.0.0.1:18090';
const username = id => id ? 'actor' + id + '@example.test' : 'officefixture';
const password = 'A!9' + secret('bootstrap');
function sql(input, concurrent=false) {
  const guard = `SET TIME ZONE 'Asia/Ho_Chi_Minh'; DO $$
    BEGIN
      IF current_database() <> 'emp03' OR current_user <> 'emp3lab'
         OR inet_server_port() IS DISTINCT FROM 55450 OR inet_server_addr() IS DISTINCT FROM inet '127.0.0.1'
         OR NOT EXISTS (SELECT FROM user_accounts WHERE username='officefixture' AND account_type='SYSTEM_OWNER')
         OR NOT EXISTS (SELECT FROM employees WHERE id=9001 AND company_email='actor1@example.test')
      THEN RAISE EXCEPTION 'Expected the isolated EMP-03 fixture'; END IF;
    END $$;`;
  const psql = process.env.EMP03_PSQL || 'D:/PostgreSQL/18/bin/psql.exe';
  const args =
    ['-X','-qAt','-w','-h','127.0.0.1','-p','55450','-U','emp3lab','-d','emp03','-v','ON_ERROR_STOP=1'];
  const opts={env:{...process.env,PGPASSWORD:secret('lab')},encoding:'utf8',windowsHide:true};
  const script=guard+'\n'+input;
  if (concurrent) return new Promise((resolve,reject)=>{
    const child=cp.execFile(psql,args,opts,(error,out,err)=>{
      if(!error) resolve('ok');
      else if(err.includes('ex_team_manager_dates')) resolve('overlap');
      else reject(Error('unexpected SQL failure'));
    });
    child.stdin.end(script);
  });
  const result = cp.spawnSync(psql,args,{...opts,input:script});
  check(result.status === 0, 'EMP03 fixture SQL failed');
  return result.stdout.replace(/\r/g,'').trim();
}
const [today,yesterday,tomorrow] = sql("select d,d-1,d+1 from (select (now() at time zone 'Asia/Ho_Chi_Minh')::date d) dates").split('|');
const random = () => crypto.randomBytes(10).toString('hex');
async function request(token, path, body, expected = 200, method = body ? 'POST' : 'GET',revision) {
  const r = await fetch(api+'/api'+path, {method,redirect:'error',body:body && JSON.stringify(body),
    headers:{ ...(revision && {'If-Match':'"'+revision+'"'}), 'Content-Type':'application/json', ...(token && {Authorization:'Bearer '+token}) }});
  const payload = await r.json().catch(()=>null);
  if (expected === null) return { status:r.status, payload };
  check(r.status===expected, method+' '+path.split('?')[0]+' expected '+expected+', received '+r.status);
  if (path!=='/auth/login') check(!/cccdCiphertext|cccdFingerprint|passwordHash|accessToken/.test(JSON.stringify(payload)), 'private response');
  return payload;
}
async function login(id) {
  const r = await request(null,'/auth/login',{username:username(id),password});
  check(r.account.username===username(id) && r.accessToken, 'fixture login');
  return r.accessToken;
}
function input(changes={}) {
  return {firstName:'Test',lastName:'Onboard',dateOfBirth:'1991-01-01',gender:'OTHER',phone:'123',
    personalEmail:random()+'@example.test',address:'Lab',cccdNumber:random(),hireDate:today,
    employeeTypeCode:'INTERN',departmentId:801,teamId:801,positionId:801,...changes};
}
const create = (token, data, status=201) => request(token,'/employees',data,status);
const get = (token,id,status) => request(token,'/employees/'+id,undefined,status);

const me=token=>request(token,'/auth/me');
const structure='/organization', leadership=structure+'/leadership';
const unit=(dept,team,date=today)=>structure+'/departments/'+dept+'/manager?date='+date+(team?'&teamId='+team:'');
const account=id=>Number(sql('select id from user_accounts where employee_id='+id));
const idOf=code=>Number(sql("select id from roles where code='"+code+"'"));
const levelGrant=(who,scope)=>who.grants.some(g=>g.permission==='employee.view' && g.scope===scope && g.source===who.managementLevel);
const hasRole=(who,code)=>who.roles.includes(code);
const deptCheck=id=>structure+'/departments/'+id+'/deactivation-check';
const teamCheck=(dept,id)=>structure+'/departments/'+dept+'/teams/'+id+'/deactivation-check';
const plus=days=>sql("select date '"+today+"'+"+days);

const preflight=(token,employee,dept,team,from=today,to,status)=>request(token,
  structure+'/departments/'+dept+'/manager-check?employeeId='+employee+'&effectiveFrom='+from+
  (team?'&teamId='+team:'')+(to?'&effectiveTo='+to:''),undefined,status);
const grant=(token,id,code,status,range={})=>request(token,'/access/accounts/'+account(id)+'/grants',
  {roleId:idOf(code),reason:'Synthetic policy check',...range},status);
const grants=()=>sql("select md5(string_agg(row_to_json(g)::text,',' order by id)) from account_roles g");
const dmlRejected=(statement,reason)=>sql(`DO $$ BEGIN
  BEGIN ${statement}; RAISE EXCEPTION 'Fixture accepted invalid data';
  EXCEPTION WHEN ${reason} THEN NULL; END;
END $$;`);
async function initial(owner) {
  const empty=await request(owner,leadership);
  check(empty.ceo.manager.state==='UNASSIGNED' && empty.hrDepartmentId===null && !empty.hrHead.manager.employeeId,
    'no inferred leadership from job, department code or role');
  const old=await request(owner,unit(801,802,yesterday));
  check(old.manager.employeeId===9008 && old.effectiveTo===today && (await request(owner,unit(801,802))).manager.state==='UNASSIGNED','half-open history');
  check((await preflight(owner,9001,801,801)).available,'valid team manager');
  check((await preflight(owner,9002,801)).available,'valid department manager');
  check(!(await preflight(owner,9003,801,801)).membershipCovered,'wrong level');
  check(!(await preflight(owner,9001,801,802)).membershipCovered,'wrong team');
  check(!(await preflight(owner,9002,802)).membershipCovered,'wrong department');
  check(!(await preflight(owner,9011,801,803)).unitActive,'inactive unit');
  check(!(await preflight(owner,9009,801,801)).activeAtStart,'pending onboarding');
  check(!(await preflight(owner,9010,801,802)).membershipCovered &&
    (await preflight(owner,9010,801,802,today,plus(5))).available,'term membership boundary');
  await preflight(owner,9001,801,804,today,undefined,400);
  await preflight(owner,9001,801,801,today,today,400);
  const member=await login(3);
  await request(member,leadership,undefined,403);
  await request(member,unit(801,801),undefined,403);
  await preflight(member,9001,801,801,today,undefined,403);
  await create(owner,input({managementLevel:'CEO'}),400);
  const ordinary=await get(owner,9003);
  const {firstName,lastName,dateOfBirth,gender,phone,personalEmail,address,version}=ordinary;
  await request(owner,'/employees/9003',{firstName,lastName,dateOfBirth,gender,phone,personalEmail,address,version,
    managementLevel:'CEO'},400,'PUT');
  await grant(owner,9004,'HR_MANAGER',400);
  console.log('PASS history, vacancy, effective membership, scope, role and profile boundaries');
}

// Seed structural examples in the private lab. SQL probes are not application commands.
async function simulatedOffices(owner) {
  const team=await login(1), dept=await login(2), hr=await login(5), head=await login(4);
  check(!levelGrant(await me(team),'TEAM') && !levelGrant(await me(dept),'DEPARTMENT'),'unassigned manager scope');
  await get(team,9003,403);
  const previous=grants();
  sql(`BEGIN;
    INSERT INTO employees(id,employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
      cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,actual_join_date,status)
    SELECT 9012,'ACTOR-12','actor12@example.test','Synthetic','Actor12',DATE '1990-01-01','OTHER',
      'contact12@example.test','123','Lab',decode(repeat('ab',29),'hex'),lpad('12',64,'0'),id,
      DATE '2020-01-01',DATE '2020-01-01','ACTIVE' FROM employee_types WHERE code='REGULAR';
    INSERT INTO employee_assignments(employee_id,position_id,effective_from,management_level,reason,provenance)
      VALUES(9012,801,DATE '2020-01-01','CEO','Synthetic CEO','EMP03');
    INSERT INTO employee_status_periods(employee_id,status,effective_from,actor_username)
      VALUES(9012,'ACTIVE',DATE '2020-01-01','officefixture');
    INSERT INTO user_accounts(username,employee_id,account_type,status,password_hash,activated_at,password_changed_at)
      SELECT 'actor12@example.test',9012,'MEMBER','ACTIVE',password_hash,now(),now()
      FROM user_accounts WHERE account_type='SYSTEM_OWNER';
    UPDATE departments SET is_hr_department=true WHERE id=802;
    INSERT INTO manager_assignments(manager_id,department_id,management_level,effective_from,effective_to)
      VALUES(9002,801,'DEPARTMENT_MANAGER',CURRENT_DATE-1,CURRENT_DATE+5),
            (9004,802,'DEPARTMENT_MANAGER',CURRENT_DATE,CURRENT_DATE+5);
    INSERT INTO manager_assignments(manager_id,team_id,management_level,effective_from,effective_to)
      VALUES(9001,801,'TEAM_MANAGER',CURRENT_DATE-1,CURRENT_DATE+2),
            (9010,802,'TEAM_MANAGER',CURRENT_DATE+1,CURRENT_DATE+5);
    COMMIT;`);
  check(previous===grants(),'no implicit grant changes');
  const ceoToken=await login(12), ceo=await me(ceoToken);
  check(ceo.accountType==='MEMBER' && ceo.managementLevel==='CEO' && ceo.grants.length===4 && !ceo.roles.length
    && levelGrant(ceo,'ORGANIZATION') && !ceo.navigationContext.personalWorkflowsSupported,'CEO is not owner');
  const record=await get(owner,9012);
  check(!record.teamId && !record.departmentId && !record.managerId && !record.m2 && !record.m3,'CEO has no superior or unit');
  const current=await request(owner,leadership);
  check(current.ceo.manager.employeeId===9012 && current.hrDepartmentId===802 && current.hrHead.manager.employeeId===9004,'offices');
  check(!hasRole(await me(head),'HR_MANAGER'),'appointment alone does not grant HR role');
  for(const date of [yesterday,plus(5)]) {
    const view=await request(owner,leadership+'?date='+date);
    check(view.hrHead.manager.state==='UNASSIGNED' && view.ceo.manager.employeeId===9012,'vacancy no CEO fallback');
  }
  for(const id of [9004,9012]) {
    await get(hr,id,403);
    const user=await get(owner,id);
    const {firstName,lastName,dateOfBirth,gender,phone,personalEmail,address,version}=user;
    await request(hr,'/employees/'+id,{firstName,lastName,dateOfBirth,gender,phone,personalEmail,address,version},403,'PUT');
    await request(hr,'/accounts/'+account(id),undefined,404);
    await request(owner,'/accounts/'+account(id));
    check(!(await request(hr,'/employees?search='+user.employeeCode)).total,'protected directory');
  }
  const redacted=await request(hr,leadership);
  check([redacted.ceo,redacted.hrHead].every(item=>item.manager.state==='NOT_AUTHORIZED' &&
    !item.manager.employeeId && !item.manager.name && !item.effectiveFrom && !item.appointmentId),'office confidentiality');
  check((await request(hr,structure+'/departments/802')).manager.state==='NOT_AUTHORIZED','structure protection');
  check(levelGrant(await me(team),'TEAM') && levelGrant(await me(dept),'DEPARTMENT'),'existing sessions gain scope');
  await get(team,9003);
  await get(team,9008,403);
  await get(dept,9008);
  await get(dept,9006,403);
  check((await request(owner,unit(801,802))).manager.state==='UNASSIGNED','vacancy no parent fallback');
  check((await request(owner,unit(801,802,tomorrow))).manager.employeeId===9010,'future boundary');
  const linked=await get(owner,9003);
  check(linked.managerId===9001 && linked.m2.id===9002 && linked.m3.id===9012,'reporting');
  check(!(await preflight(owner,9007,801,801)).available,'occupied');
  check((await preflight(owner,9007,801,801,plus(2))).available,'adjacent term');
  const impact=await request(owner,deptCheck(801)), future=await request(owner,teamCheck(801,802));
  check(impact.currentManagers===2 && impact.futureManagers===1 && future.futureManagers===1 && !future.allowed,'lifecycle counts');
  const disable=structure+'/departments/801/teams/802/deactivate', body={reason:'Synthetic check',confirmed:true};
  await request(owner,disable,body,409,'POST','0'.repeat(64));
  await request(owner,disable,body,409,'POST',future.revision);
  console.log('PASS CEO, HR Head, protected access, active scopes, vacancies, lifecycle and stale deactivation');
}

async function policyChecks(owner) {
  const team=await login(1), dept=await login(2), hr=await login(5);
  // A broad organization.view cannot extend TEAM employee.view. Additional synthetic role only.
  sql(`BEGIN;
    insert into roles(code,name,default_scope,active) values('LAB_READ','Fixture organization read','ORGANIZATION',true);
    insert into role_permissions(role_id,permission_id) select r.id,p.id from roles r cross join permissions p
      where r.code='LAB_READ' and p.code='organization.view';
    insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason)
      select u.id,r.id,now(),o.id,'Synthetic separate source' from user_accounts u cross join roles r cross join user_accounts o
      where u.employee_id in (9001,9002) and r.code='LAB_READ' and o.account_type='SYSTEM_OWNER';
    COMMIT;`);
  check((await request(team,unit(801,801))).manager.employeeId===9001,'covered same team');
  const vacantOutside=await request(team,unit(801,802));
  const occupiedOutside=await request(team,unit(801,802,tomorrow));
  check(vacantOutside.manager.state==='NOT_AUTHORIZED' && JSON.stringify(vacantOutside)===JSON.stringify(occupiedOutside),
    'organization.view cannot reveal dates of vacancies beyond employee.view scope');
  check((await request(team,structure+'/departments/801/teams/802')).team.manager.state==='NOT_AUTHORIZED',
    'same protection on organization team detail');
  check((await request(dept,structure+'/departments/801/teams/802')).team.manager.state==='UNASSIGNED'
    && (await request(dept,unit(801,802,tomorrow))).manager.employeeId===9010,
    'department permission still covers both dates for its own teams');
  await preflight(hr,9004,802,null,yesterday,today,403);
  await preflight(team,9010,801,802,today,tomorrow,403);
  await get(team,9008,403);
  await grant(hr,9004,'HR_MANAGER',403);
  await grant(owner,9002,'HR_MANAGER',400);
  await grant(owner,9004,'HR_MANAGER',400,{effectiveTo:plus(7)+'T00:00:00+07:00'});
  // A synthetic legacy vacancy in the grant history cannot be repaired via a standalone grant.
  await grant(owner,9004,'HR_MANAGER',400);
  await get(hr,9004,403);
  const priorRoles=grants();
  sql("update manager_assignments set effective_to=current_date,version=version+1 where manager_id in (9001,9002)");
  check(!levelGrant(await me(team),'TEAM') && !levelGrant(await me(dept),'DEPARTMENT') &&
    hasRole(await me(team),'LAB_READ') && grants()===priorRoles,'existing sessions lose scope not roles');
  check((await request(dept,unit(801,802))).manager.state==='NOT_AUTHORIZED',
    'same session loses vacancy visibility at exclusive term end');
  await get(team,9003,403);
  check((await get(owner,9003)).managerId===null,'vacant team');
  console.log('PASS same-grant, direct HR grant denial, existing sessions and role preservation');
}

async function constraints(owner) {
  // Negative cases intentionally exercise PostgreSQL constraints on the isolated fixture.
  dmlRejected('update departments set is_hr_department=true where id=801','unique_violation');
  dmlRejected(`insert into manager_assignments(manager_id,team_id,management_level,effective_from)
    values(9003,801,'TEAM_MANAGER',CURRENT_DATE)`,'foreign_key_violation');
  dmlRejected(`insert into manager_assignments(manager_id,team_id,management_level,effective_from)
    values(9001,802,'TEAM_MANAGER',CURRENT_DATE+8)`,'foreign_key_violation');
  dmlRejected(`insert into manager_assignments(manager_id,department_id,management_level,effective_from)
    values(9006,802,'DEPARTMENT_MANAGER',CURRENT_DATE)`,'exclusion_violation');
  dmlRejected(`insert into manager_assignments(manager_id,team_id,management_level,effective_from)
    values(9010,802,'TEAM_MANAGER',CURRENT_DATE+5)`,'foreign_key_violation');
  dmlRejected(`insert into manager_assignments(manager_id,team_id,management_level,effective_from)
    values(9012,801,'CEO',CURRENT_DATE)`,'check_violation');
  dmlRejected(`insert into employees(id,employee_code,company_email,first_name,last_name,date_of_birth,gender,personal_email,phone,address,
      cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date,status)
      select 9013,'ACTOR-13','actor13@example.test','Synthetic','Actor13',DATE '1990-01-01','OTHER',
      'contact13@example.test','123','Lab',decode(repeat('ab',29),'hex'),lpad('13',64,'0'),id,
      CURRENT_DATE,'PENDING_ONBOARDING' from employee_types where code='INTERN';
    insert into employee_assignments(employee_id,position_id,effective_from,management_level,reason,provenance)
      values(9013,801,CURRENT_DATE,'CEO','Duplicate','EMP03')`,'exclusion_violation');
  check(sql('select count(*) from employees where id=9013')==='0','duplicate CEO rollback');
  const race=await Promise.all([9001,9007].map(person=>sql(`BEGIN;
    insert into manager_assignments(manager_id,team_id,management_level,effective_from,effective_to)
      values(${person},801,'TEAM_MANAGER',CURRENT_DATE+8,CURRENT_DATE+12);
    select pg_sleep(0.3); COMMIT;`,true)));
  check(race.sort().join()==='ok,overlap','database concurrency');
  check((await request(owner,unit(801,801,plus(8)))).manager.state==='ASSIGNED'
    && (await request(owner,unit(801,801,plus(12)))).manager.state==='UNASSIGNED','racing term boundaries');
  const original=await create(owner,input());
  const normal=await request(owner,'/employees/'+original.employee.id+'/confirm-join',
    {version:original.employee.version,actualJoinDate:today});
  check(normal.status==='ACTIVE' && normal.managementLevel==='EMPLOYEE' && !normal.managerId && !normal.m2
    && normal.m3.id===9012 && (await request(owner,'/employees?search='+normal.employeeCode)).total===1,'onboarding and directory');
  console.log('PASS database CEO singleton, exclusions, temporal FK, concurrency, ordinary onboarding and directory');
}

function policy() {
  const template=require('../iam/approved-template.v1.json');
  const init=require('../iam/default-role-initialization.v1.json');
  const expected=template.levels.flatMap(l=>l.grants.map(g=>[l.level,g.permission,g.scope,g.mandatory?'t':'f'].join('|')))
    .concat(template.roles.flatMap(r=>r.permissions.map(p=>[r.code,p,r.scope,'f'].join('|'))));
  const actual=sql(`select m.management_level,p.code,m.scope,m.mandatory from management_level_permissions m
    join permissions p on p.id=m.permission_id union all
    select r.code,p.code,r.default_scope,false from role_permissions rp join roles r on rp.role_id=r.id
    join permissions p on p.id=rp.permission_id where r.code<>'LAB_READ'`).split('\n');
  check(expected.length===41 && expected.sort().join()===actual.sort().join(),'matrix 41');
  const defaults=sql("select code,active,default_scope from roles where code<>'LAB_READ'").split('\n');
  check(init.roles.map(r=>[r.code,r.active?'t':'f',r.scope].join('|')).sort().join()===defaults.sort().join(),'four roles');
  const migration=sql('select version from flyway_schema_history where success order by installed_rank desc limit 1');
  const expectedSize={'37.1':'140','37.2':'142','37.3':'147','57':'196','58':'205','59':'214'}[migration];
  check(expectedSize && sql("select count(*) from permissions where active")===expectedSize,'leadership catalog');
}
async function commands(owner) {
  const member=await login(3), hr=await login(5);
  const base={confirmed:true,reason:'Synthetic independent decision'};
  const revision=async (departmentId,employeeId)=>{
    const query=departmentId?'?departmentId='+departmentId+(employeeId?'&employeeId='+employeeId:''):'';
    const result=await request(owner,leadership+'/revision'+query);
    check(result.businessDate===today && /^[a-f0-9]{64}$/.test(result.revisionToken),'business revision');
    return result.revisionToken;
  };
  const post=(path,data,status,rev,actor=owner)=>request(actor,path,data,status,'POST',rev);
  const state=()=>sql(`select md5(concat_ws('|',
      (select string_agg(row_to_json(d)::text,',' order by id) from departments d),
      (select string_agg(row_to_json(a)::text,',' order by id) from employee_assignments a),
      (select string_agg(row_to_json(m)::text,',' order by id) from manager_assignments m),
      (select string_agg(row_to_json(g)::text,',' order by id) from account_roles g),
      (select string_agg(concat(id,status,token_version),',' order by id) from user_accounts),
      (select count(*) from employees),(select count(*) from employee_history),
      (select count(*) from audit_logs)))`);
  async function rollback(action,fn) {
    const prior=state();
    sql("alter table audit_logs add constraint emp03_failure check(action <> '"+action+"') not valid");
    try { await fn(); } finally { sql('alter table audit_logs drop constraint emp03_failure'); }
    check(state()===prior,action+' rollback');
  }
  const ceo=leadership+'/ceo', first=await revision();
  const profile=input({...base,firstName:'Chief',lastName:'Fixture',employeeTypeCode:'REGULAR'});
  delete profile.departmentId; delete profile.teamId;
  await request(member,leadership+'/revision',undefined,403);
  await post(ceo,profile,403,first,member);
  await post(ceo,{...profile,departmentId:801},400,first);
  await post(ceo,{...profile,hireDate:yesterday},400,first);
  await post(ceo,{...profile,confirmed:false},400,first);
  await post(ceo,profile,400);
  await post(ceo,profile,409,'0'.repeat(64));
  await rollback('CEO_INITIALIZED',()=>post(ceo,profile,409,first));
  const {employee:chief}=await post(ceo,profile,201,first);
  check(chief.managementLevel==='CEO' && chief.status==='PENDING_ONBOARDING' && !chief.teamId &&
    !chief.departmentId && /^LAB-\d{6}$/.test(chief.employeeCode) && chief.companyEmail==='chief.fixture@example.test',
    'CEO allocation without units');
  check(sql("select account_type,status from user_accounts where employee_id="+chief.id)==='MEMBER|PENDING_ACTIVATION'
    && sql("select count(*) from account_roles where account_id="+account(chief.id))==='0','CEO member only');
  check(!chief.actions.includes('CANCEL_ONBOARDING'),'no generic CEO cancellation');
  await post('/employees/'+chief.id+'/cancel-onboarding',{version:chief.version,reason:base.reason,evidenceAssetId:1},409);
  await post(ceo,profile,409,await revision());
  await post('/employees/'+chief.id+'/confirm-join',{version:chief.version,actualJoinDate:yesterday},400);
  await post('/employees/'+chief.id+'/confirm-join',{version:chief.version,actualJoinDate:today},200);
  check((await request(owner,leadership)).ceo.manager.employeeId===chief.id,'confirmed CEO');
  await get(hr,chief.id,403);
  console.log('PASS dedicated CEO, allocation, account, onboarding, singleton, protected access and rollback');

  const path=id=>structure+'/departments/'+id;
  const designate=id=>path(id)+'/designate-hr';
  const appoint=id=>path(id)+'/manager-assignments';
  const finish=(id,term)=>appoint(id)+'/'+term.appointmentId+'/terminate';
  const start=(employeeId,teamId,extra={})=>({...base,employeeId,teamId,effectiveFrom:today,...extra});
  const stop=(employeeId,effectiveTo,extra={})=>({...base,employeeId,effectiveTo,...extra});
  const hrRev=await revision(802);
  await post(designate(802),base,403,hrRev,hr);
  await post(designate(803),base,400,await revision(803));
  await post(designate(802),{...base,reason:' '},400,hrRev);
  await rollback('HR_DEPARTMENT_DESIGNATED',()=>post(designate(802),base,409,hrRev));
  const teamRev=await revision(801,9003), teamBody=start(9003,801);
  await post(appoint(801),teamBody,403,teamRev,member);
  await post(appoint(801),start(9003,802),400,teamRev);
  await post(appoint(801),start(9003,801,{effectiveFrom:yesterday}),400,teamRev);
  await post(appoint(801),start(9009,801),400,await revision(801,9009));
  await post(appoint(801),start(9010,802),409,await revision(801,9010));
  await rollback('MANAGER_APPOINTED',()=>post(appoint(801),teamBody,409,teamRev));
  const competing=await revision(801,9005);
  const race=await Promise.all([post(appoint(801),teamBody,null,teamRev),
    post(appoint(801),start(9005,801),null,competing)]);
  check(race.map(x=>x.status).sort().join()==='201,409','one concurrent appointment commits');
  const team=race.find(x=>x.status===201).payload;
  const winner=team.employeeId, loser=winner===9003?9005:9003;
  const jwt=winner===9003?member:hr;
  check((await me(jwt)).managementLevel==='TEAM_MANAGER' && levelGrant(await me(jwt),'TEAM'),'current JWT team grant');
  check(sql("select management_level,effective_to from employee_assignments where employee_id="+winner+
    " and effective_from='2020-01-01'")==='EMPLOYEE|'+today,'history preserved');
  await post(appoint(801),teamBody,409,teamRev);
  await post(appoint(801),start(loser,801),409,await revision(801,loser));
  const endTeam=finish(801,team), tr=await revision(801,winner), stopTeam=stop(winner,tomorrow);
  await post(endTeam,stopTeam,403,tr,member);
  await post(endTeam,stop(winner,today),400,tr);
  await rollback('MANAGER_TERMINATED',()=>post(endTeam,stopTeam,409,tr));
  await post(endTeam,stopTeam,200,tr);
  await post(endTeam,stopTeam,409,tr);
  check((await request(owner,unit(801,801,tomorrow))).manager.state==='UNASSIGNED'
    && (await request(owner,unit(801,801))).manager.employeeId===winner,'team end exclusive');
  check(sql('select management_level,department_id,team_id,position_id from employee_assignments where employee_id='+
    winner+" and effective_period @> (current_date+1)")==='EMPLOYEE|801|801|801','restored unchanged unit');
  const scheduled=start(loser,null,{effectiveFrom:tomorrow,effectiveTo:plus(6)});
  const dept=await post(appoint(801),scheduled,201,await revision(801,loser));
  const impact=await request(owner,deptCheck(801));
  check(impact.currentManagers===1 && impact.futureManagers===1 && !impact.allowed,'current and future lifecycle');
  await post(path(801)+'/deactivate',base,409,impact.revision);
  await post(designate(801),base,409,await revision(801));
  const scheduledReturn=()=>sql("select id,version from employee_assignments where employee_id="+loser+
    " and effective_from=current_date+6");
  const priorReturn=scheduledReturn();
  await post(finish(801,dept),stop(loser,plus(4)),200,await revision(801,loser));
  check(priorReturn && priorReturn===scheduledReturn() &&
    (await request(owner,unit(801,null,tomorrow))).manager.employeeId===loser &&
    (await request(owner,unit(801,null,plus(4)))).manager.state==='UNASSIGNED','early close preserves scheduled return');
  check(sql("select count(*) from employee_assignments where employee_id="+loser+
    " and management_level='EMPLOYEE' and effective_period @> (current_date+4)")==='1','bridge level');
  console.log('PASS racing API, stale token, level revisions, same JWT, team, department, lifecycle and audit rollback');

  await post(designate(802),base,204,hrRev);
  await post(designate(802),base,409,await revision(802));
  check((await request(owner,leadership)).hrDepartmentId===802,'explicit HR flag');
  const candidate=9004, hrStart=start(candidate,null,{confirmHrManagerGrant:true});
  const old=await login(4);
  const startRev=await revision(802,candidate);
  await post(appoint(802),start(candidate),400,startRev);
  await post(appoint(802),hrStart,403,startRev,hr);
  await rollback('ROLE_GRANTED',()=>post(appoint(802),hrStart,409,startRev));
  await rollback('MANAGER_APPOINTED',()=>post(appoint(802),hrStart,409,startRev));
  const head=await post(appoint(802),hrStart,201,startRev);
  const grantId=head.hrManagerGrantId;
  const binding=()=>sql("select g.hr_appointment_id=m.id,g.valid_from=m.effective_from::timestamptz,"+
    "g.valid_to is not distinct from m.effective_to::timestamptz,r.code from account_roles g join roles r on r.id=g.role_id "+
    "join manager_assignments m on m.id=g.hr_appointment_id join user_accounts u on u.id=g.account_id and u.employee_id=m.manager_id "+
    "where g.id="+grantId+" and m.id="+head.appointmentId);
  check(grantId && binding()==='t|t|t|HR_MANAGER','exact HR provenance, start and end');
  await request(old,'/auth/me',undefined,401);
  const headToken=await login(4);
  check(hasRole(await me(headToken),'HR_MANAGER'),'HR office role');
  await get(hr,candidate,403);
  await get(headToken,chief.id,403);
  await grant(owner,candidate,'HR_MANAGER',400);
  const direct='/access/accounts/'+account(candidate)+'/grants';
  const options=await request(owner,'/access/accounts/'+account(candidate)+'/grant-options');
  check(!options.roles.some(role=>role.code==='HR_MANAGER') &&
    !options.revocableGrantIds.includes(grantId),'HR direct actions absent');
  await post(direct+'/'+grantId+'/revoke',{reason:base.reason},409);
  const lifecycle=action=>request(owner,'/accounts/'+account(candidate)+'/lifecycle/'+action,{reason:base.reason});
  const prior=grants();
  await lifecycle('LOCK');
  await request(headToken,'/auth/me',undefined,401);
  await lifecycle('UNLOCK');
  check(hasRole(await me(await login(4)),'HR_MANAGER') && grants()===prior,'lock independent of grant');
  const end=finish(802,head), endBody=stop(candidate,tomorrow,{confirmHrManagerEnd:true});
  await post(end,endBody,409,startRev);
  const er=await revision(802,candidate);
  await post(end,stop(candidate,tomorrow),400,er);
  await rollback('ROLE_REVOKED',()=>post(end,endBody,409,er));
  await rollback('MANAGER_TERMINATED',()=>post(end,endBody,409,er));
  await post(end,endBody,200,er);
  check(binding()==='t|t|t|HR_MANAGER' && (await request(owner,leadership+'?date='+tomorrow)).hrHead.manager.state==='UNASSIGNED'
    && hasRole(await me(await login(4)),'HR_MANAGER'),'HR membership until exclusive date');
  // Give this synthetic actor independent configuration authority, without editing default links.
  sql(`BEGIN;
    insert into roles(code,name,default_scope,active) values('LAB_READ','Synthetic independent authority','ORGANIZATION',true);
    insert into role_permissions(role_id,permission_id) select r.id,p.id from roles r cross join permissions p
      where r.code='LAB_READ' and p.code='role.configure';
    insert into account_roles(account_id,role_id,valid_from,granted_by_id,reason)
      select u.id,r.id,now(),o.id,'Synthetic separate authority' from user_accounts u cross join roles r cross join user_accounts o
      where u.employee_id=9004 and r.code='LAB_READ' and o.account_type='SYSTEM_OWNER';
    COMMIT;`);
  const actingHead=await login(4);
  const currentHead=await me(actingHead);
  const rolePath='/access/roles/'+idOf('HR_MANAGER');
  const {code,name,description,scope,active,permissions,version,canConfigure}=await request(actingHead,rolePath);
  check(['role.configure',...permissions].every(permission=>currentHead.grants.some(g=>g.permission===permission &&
    g.scope==='ORGANIZATION')) && !canConfigure,'scheduled end retains self-delegation guard');
  const unchanged={code,name,description,scope,active,permissions,version,reason:'Synthetic delegation boundary'};
  await request(actingHead,rolePath,unchanged,403,'PUT');
  await request(owner,rolePath,{...unchanged,active:false},409,'PUT');
  check(binding()==='t|t|t|HR_MANAGER' && (await request(owner,rolePath)).version===version,'role and appointment unchanged');
  console.log('PASS scheduled HR end prevents self-configuration and premature deactivation');
  await lifecycle('DISABLE');
  check(binding()==='t|t|t|HR_MANAGER','disabled account retains history');
  check(sql("select count(*) from audit_logs where actor_id=(select id from user_accounts where account_type='SYSTEM_OWNER') "+
    "and reason='Synthetic independent decision' and action in ('CEO_INITIALIZED','HR_DEPARTMENT_DESIGNATED','MANAGER_APPOINTED',"+
    "'MANAGER_TERMINATED','ROLE_GRANTED','ROLE_REVOKED')")==='10','exact command audits');
  console.log('PASS designation, HR grant and termination, direct path rejection, account lifecycle, rollback and audit');

  const unlinked=(await create(owner,input({departmentId:802,teamId:804}))).employee;
  await post('/employees/'+unlinked.id+'/confirm-join',{actualJoinDate:today,version:unlinked.version},200);
  const offer=start(unlinked.id,null,{effectiveFrom:tomorrow,confirmHrManagerGrant:true});
  const missingAccountState=state();
  await post(appoint(802),offer,400,await revision(802,unlinked.id));
  check(state()===missingAccountState,'HR requires account and preserves source on failure');
  const onDayOne=await post(appoint(802),start(unlinked.id,804,{effectiveTo:tomorrow}),201,await revision(802,unlinked.id));
  check(onDayOne.managementLevel==='TEAM_MANAGER' && !onDayOne.hrManagerGrantId &&
    (await get(owner,unlinked.id)).managementLevel==='TEAM_MANAGER','same-day level, team in HR is not HR Head');

  const futureStart=start(9006,null,{effectiveFrom:tomorrow,effectiveTo:plus(6),confirmHrManagerGrant:true});
  const future=await post(appoint(802),futureStart,201,await revision(802,9006));
  check(!hasRole(await me(await login(6)),'HR_MANAGER') &&
    (await request(owner,leadership+'?date='+tomorrow)).hrHead.manager.employeeId===9006 &&
    (await request(owner,leadership+'?date='+plus(6))).hrHead.manager.state==='UNASSIGNED','future HR grant not effective today');
  await post(finish(802,future),stop(9006,plus(4),{confirmHrManagerEnd:true}),200,await revision(802,9006));
  check(sql(`select count(*) from manager_assignments m join departments d on d.id=m.department_id
    where d.is_hr_department and 1<>(select count(*) from account_roles g join roles r on r.id=g.role_id
    join user_accounts a on a.id=g.account_id where a.employee_id=m.manager_id and g.hr_appointment_id=m.id
    and r.code='HR_MANAGER' and g.valid_from=m.effective_from::timestamptz
    and g.valid_to is not distinct from m.effective_to::timestamptz)`)==='0','one matching grant per HR term');
  const normal=await grant(owner,9007,'HR_SPECIALIST',201);
  await request(owner,'/access/accounts/'+account(9007)+'/grants/'+normal.id+'/revoke',{reason:'Ordinary fixture'},204);
  console.log('PASS HR account eligibility, first-day level, future HR intervals, ordinary grant and revoke');
}

async function main() {
  const owner=await login(0);
  check(sql("select count(*) from employees")==='11','fresh fixture required');
  policy();
  if (process.argv.includes('--commands')) {
    await commands(owner);
    policy();
    console.log('PASS exact 41 links, 4 role defaults, version-specific catalog');
    return;
  }
  await initial(owner);
  await simulatedOffices(owner);
  await policyChecks(owner);
  await constraints(owner);
  policy();
  console.log('PASS exact 41 links, 4 role defaults, version-specific catalog');
}
main().catch(error=>{console.error(error.message);process.exitCode=1;});
