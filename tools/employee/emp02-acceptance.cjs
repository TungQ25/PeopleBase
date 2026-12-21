// Synthetic EMP-02 lab only. No shared database or Development configuration.
const fs = require('node:fs'), cp = require('node:child_process'), crypto = require('node:crypto');
const lab = process.env.EMP02_LAB;
function check(ok, label) { if (!ok) throw Error(label); }
check(lab && require('node:path').isAbsolute(lab), 'Expected an isolated EMP02_LAB path');
const secret = name => fs.readFileSync(lab + '/' + name + '.secret', 'utf8');
const api = 'http://127.0.0.1:18089', ui = 'http://127.0.0.1:5180';
const username = id => id ? 'actor' + id + '@example.test' : 'onboardfixture';
const password = 'A!9' + secret('bootstrap');
function sql(input) {
  const guard = `DO $$
    BEGIN
      IF current_database() <> 'emp02' OR current_user <> 'emp2lab'
         OR inet_server_port() IS DISTINCT FROM 55449 OR inet_server_addr() IS DISTINCT FROM inet '127.0.0.1'
         OR NOT EXISTS (SELECT FROM user_accounts WHERE username='onboardfixture' AND account_type='SYSTEM_OWNER')
         OR NOT EXISTS (SELECT FROM employees WHERE id=9001 AND company_email='actor1@example.test')
      THEN RAISE EXCEPTION 'Expected the isolated EMP-02 fixture'; END IF;
    END $$;`;
  const result = cp.spawnSync(process.env.EMP02_PSQL || 'D:/PostgreSQL/18/bin/psql.exe',
    ['-X','-qAt','-w','-h','127.0.0.1','-p','55449','-U','emp2lab','-d','emp02','-v','ON_ERROR_STOP=1'],
    { input: guard+'\n'+input, env:{...process.env,PGPASSWORD:secret('lab')}, encoding:'utf8', windowsHide:true });
  check(result.status === 0, 'EMP02 fixture SQL failed');
  return result.stdout.trim();
}
const [today,yesterday,tomorrow] = sql("select d,d-1,d+1 from (select (now() at time zone 'Asia/Ho_Chi_Minh')::date d) dates").split('|');
const random = () => crypto.randomBytes(10).toString('hex');
async function request(token, path, body, expected = 200, method = body ? 'POST' : 'GET') {
  const r = await fetch(api+'/api'+path, {method,redirect:'error',body:body && JSON.stringify(body),
    headers:{ 'Content-Type':'application/json', ...(token && {Authorization:'Bearer '+token}) }});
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
const join = (token,person,changes={},status) => request(token,'/employees/'+person.id+'/confirm-join',
  {version:person.version,actualJoinDate:today,...changes},status);
const close = (token,person,changes={},status) => request(token,'/employees/'+person.id+'/cancel-onboarding',
  {version:person.version,reason:'Synthetic closure',evidenceAssetId:9000,...changes},status);
function profile(e, changes) {
  const {firstName,lastName,dateOfBirth,gender,phone,personalEmail,address,version} = e;
  return {firstName,lastName,dateOfBirth,gender,phone,personalEmail,address,version,...changes};
}
const snapshot = () => sql(`select (select count(*) from employees),(select count(*) from employee_assignments),
  (select count(*) from employee_history),(select count(*) from user_accounts),(select count(*) from account_roles),
  (select count(*) from employee_status_periods)`);
const policy = () => sql(`select count(*), (select count(*) from management_level_permissions),
  (select count(*) from role_permissions rp join roles r on r.id=rp.role_id where r.code not like 'LAB%'),
  (select count(*) from account_roles) from permissions where active`);
const update = (token,p,changes,status) => request(token,'/employees/'+p.id,profile(p,changes),status,'PUT');
async function rollback(action,work) {
  const before=snapshot();
  sql("ALTER TABLE employee_history ADD CONSTRAINT emp02_probe CHECK (action <> '"+action+"') NOT VALID");
  try { await work(); } finally { sql('ALTER TABLE employee_history DROP CONSTRAINT emp02_probe'); }
  check(snapshot()===before,'partial changes after '+action);
}
function protectedIdentity(person,data) {
  const [hex,digest]=sql("select encode(cccd_ciphertext,'hex'),cccd_fingerprint from employees where id="+person.id).split('|');
  const mac=(key,value)=>crypto.createHmac('sha256',key).update(value).digest();
  const key=Buffer.from(secret('key'),'base64'), bytes=Buffer.from(hex,'hex');
  check(mac(mac(key,'PeopleBase CCCD equality v1'),data.cccdNumber).toString('hex')===digest,'HMAC');
  const d=crypto.createDecipheriv('aes-256-gcm',mac(key,'PeopleBase CCCD encryption v1'),bytes.subarray(0,12));
  d.setAuthTag(bytes.subarray(-16));
  check(Buffer.concat([d.update(bytes.subarray(12,-16)),d.final()]).toString()===data.cccdNumber,'AES-GCM');
  const log=fs.readFileSync(lab+'/server.log','utf8');
  for (const value of [hex,digest,data.cccdNumber]) {
    check(!log.includes(value) && !JSON.stringify(person).includes(value),'identity leaked');
  }
}
async function apiTests() {
  const owner=await login(0);
  if(sql('select count(*) from organization_settings where revision=1 and approved_at is null')==='1') {
    const before = snapshot();
    await create(owner,input(),400);
    check(snapshot()===before,'missing policy rollback');
    sql("update organization_settings set approved_by_id=(select id from user_accounts where account_type='SYSTEM_OWNER'),approved_at=clock_timestamp(),version=version+1 where revision=1 and approved_at is null");
    console.log('PASS missing effective settings, draft and future ignored');
  }
  const [team,dept,writer,closer,reader,hr]=await Promise.all([1,2,3,4,5,6].map(login));
  const before=snapshot(),baseline=policy();
  const migration=sql('select version from flyway_schema_history where success order by installed_rank desc limit 1');
  const catalogSize={'37':136,'37.1':140,'37.2':142,'37.3':147,'57':196,'58':205,'59':214}[migration];
  check(catalogSize && baseline.startsWith(catalogSize+'|12|29|'),'policy baseline for Flyway '+migration);
  for(const key of Object.keys(input())) await create(owner,input({[key]:null}),400);
  for(const invalid of [{teamId:804},{teamId:803},{departmentId:803,teamId:805},{positionId:802},
    {employeeTypeCode:'INACTIVE_LAB'},{employeeTypeCode:'UNKNOWN'},{employeeCode:'CUSTOM'},
    {companyEmail:'synthetic@example.test'},{managementLevel:'CEO'},{actualJoinDate:today},
    {personalEmail:'bad'},{hireDate:'1991-01-01'},{cccdNumber:'  '},{gender:'BAD'}]) {
    await create(owner,input(invalid),400);
  }
  await create(reader,input(),403);
  await create(team,input({teamId:802}),403);
  await create(team,input({employeeTypeCode:'REGULAR'}),403);
  const options=await request(team,'/employees/teams?departmentId=801');
  check(options.length===1 && options[0].id===801 && !options[0].canProvision,'team options');
  await request(team,'/employees/teams?departmentId=802',undefined,403);
  check(before===snapshot(),'invalid request changed data');
  await rollback('CREATED',()=>create(owner,input(),409));
  console.log('PASS required fields, protected inputs, assignment, scope, provisioning gate, rollback');

  const name={firstName:'Đặng',lastName:'Vũ',hireDate:sql("select date '"+today+"'+50")};
  const rows=[input(name),input(name)];
  const [a,b]=(await Promise.all(rows.map(data=>create(owner,data)))).map(r=>r.employee);
  check(a.companyEmail!==b.companyEmail && a.employeeCode!==b.employeeCode,'allocation collision');
  for(const [i,p] of [a,b].entries()) {
    check(/^LAB-\d{6,}$/.test(p.employeeCode) && /^dang\.vu(?:\+\d+)?@example\.test$/.test(p.companyEmail),'current naming policy');
    check(p.status==='PENDING_ONBOARDING' && !p.actualJoinDate && p.assignmentFrom===today && !p.assignmentTo
      && p.teamId===801 && p.departmentId===801 && p.positionId===801 && p.managementLevel==='EMPLOYEE'
      && !p.accountId && p.businessDate===today && p.actions.includes('CONFIRM_JOIN'),'initial assignment');
    protectedIdentity(p,rows[i]);
  }
  const duplicate=await create(owner,rows[0],409);
  check(duplicate.fieldErrors.cccdNumber,'duplicate identity field');
  const c=input();
  const race=await Promise.all([create(owner,c,null),create(owner,c,null)]);
  check(race.map(r=>r.status).sort().join()==='201,409','duplicate race');
  console.log('PASS identity allocation, Unicode collisions, HMAC, AES-GCM, concurrent duplicate, current assignment');

  const receipt=(await create(writer,input())).employee;
  check(!receipt.profileVisible && receipt.employeeCode && !receipt.personalEmail && !receipt.actions.length,'create receipt');
  await get(writer,receipt.id,403);
  await join(writer,receipt,{},403);
  const closedReceipt=await close(closer,receipt,{evidenceAssetId:9004});
  check(!closedReceipt.profileVisible && !closedReceipt.companyEmail && !closedReceipt.personalEmail,'closure receipt');
  for(const id of [9007,9008]) {
    await join(hr,{id,version:0},{},403);
    await close(hr,{id,version:0},{evidenceAssetId:9006},403);
  }
  const outside=(await create(owner,input({teamId:802}))).employee;
  await join(team,outside,{},403);
  await close(team,outside,{evidenceAssetId:9001},403);
  await close(dept,outside,{evidenceAssetId:9002},403);
  await join(dept,outside);
  const pending=(await create(team,input())).employee;
  await join(reader,pending,{},403);
  await close(reader,pending,{},403);
  await join(team,pending);
  check(!(await get(reader,a.id)).actions.length,'read only');
  console.log('PASS separate authority, limited receipts, protected CEO/HR Head, team and department');

  await join(owner,a,{actualJoinDate:tomorrow},400);
  await join(owner,a,{actualJoinDate:a.dateOfBirth},400);
  await join(owner,a,{actualJoinDate:null},400);
  await join(owner,a,{status:'ACTIVE'},400);
  await close(owner,a,{reason:'   '},400);
  for (const evidenceAssetId of [null,9001,999999]) await close(owner,a,{evidenceAssetId},400);
  const late=(await create(owner,input({hireDate:yesterday}))).employee;
  await join(owner,late,{},400);
  await join(owner,late,{reason:'Late'},400);
  await rollback('JOIN_CONFIRMED',()=>join(owner,late,{reason:'Late',evidenceAssetId:9000},409));
  const active=await join(owner,late,{reason:'Late',evidenceAssetId:9000});
  check(active.actualJoinDate===today && active.status==='ACTIVE' && active.version>late.version,'confirmed join');
  check(sql(`select count(*) from employee_history h join employee_status_periods p using(employee_id)
    where h.employee_id=${late.id} and h.action='JOIN_CONFIRMED' and h.reason='Late' and h.evidence_asset_id=9000
    and h.actor_username='onboardfixture' and p.status='ACTIVE' and p.effective_from='${today}'`)==='1','join history');
  await join(owner,active,{},409);
  await close(owner,active,{},409);
  await update(owner,a,{departmentId:802},400);
  await update(owner,a,{employeeCode:'CUSTOM'},400);
  const edited=await update(owner,a,{firstName:'Edited',personalEmail:random()+'@example.test'});
  check(edited.employeeCode===a.employeeCode && edited.companyEmail===a.companyEmail,'identity immutable');
  await join(owner,a,{},409);
  await close(owner,a,{},409);
  await join(owner,a,{version:undefined},409);
  const outcomes=await Promise.all([join(owner,edited,{},null),close(owner,edited,{},null)]);
  check(outcomes.map(r=>r.status).sort().join()==='200,409','conflicting transitions');
  check(sql("select count(*) from employee_history where employee_id="+a.id+" and action in ('JOIN_CONFIRMED','ONBOARDING_CANCELLED')")==='1','conflicting audit');
  const page=await request(owner,'/employees?search='+active.employeeCode);
  check(page.total===1 && page.items[0].id===late.id && !('personalEmail' in page.items[0]) && !('address' in page.items[0]),'directory regression');
  check(policy()===baseline,'automatic grants');
  console.log('PASS dates, evidence, status period, audit rollback, stale and conflicting commands, profile and directory');
  await accountTests(owner,hr);
}
async function accountTests(owner,hr) {
  for(const state of ['PENDING_ACTIVATION','ACTIVE','LOCKED']) {
    const baseline=policy();
    const {employee:p,provisioningWarning}=await create(hr,input({employeeTypeCode:'REGULAR'}));
    const detail=await get(owner,p.id);
    const id=detail.accountId;
    check(id && detail.accountStatus==='PENDING_ACTIVATION' && !detail.personalEmailEditable && provisioningWarning
      && policy()===baseline,'account creation without grant or delivery');
    await update(owner,detail,{personalEmail:random()+'@example.test'},400);
    if(state!=='PENDING_ACTIVATION') sql(`UPDATE user_accounts SET status='${state}',activated_at=current_timestamp,
      password_changed_at=current_timestamp,password_hash=(select password_hash from user_accounts where account_type='SYSTEM_OWNER')
      WHERE id=${id}`);
    sql(`INSERT INTO account_action_tokens(account_id,purpose,digest,email_snapshot,issued_at,expires_at)
      values(${id},'${state==='PENDING_ACTIVATION'?'ACTIVATION':'PASSWORD_RESET'}','${crypto.randomBytes(32).toString('hex')}',
      'synthetic@example.test',now(),now()+interval '1 hour');
      INSERT INTO account_roles(account_id,role_id,valid_from,granted_by_id,reason)
      select ${id},r.id,now(),u.id,'Synthetic existing grant' from roles r cross join user_accounts u
      where r.code='LAB_VIEW' and u.account_type='SYSTEM_OWNER';`);
    const outcome=()=>sql(`SELECT status,token_version,
      (select count(*) from account_action_tokens where account_id=u.id and revoked_at is null and consumed_at is null),
      (select count(*) from audit_logs where entity_id=u.id and action='ACCOUNT_DISABLED_BY_EMPLOYEE_LIFECYCLE'
        and actor_id=(select id from user_accounts where account_type='SYSTEM_OWNER') and reason='Synthetic closure')
      from user_accounts u where id=${id}`);
    const previous=outcome();
    const preserved=()=>sql(`select md5(row_to_json(a)::text),md5(row_to_json(g)::text)
      from employee_assignments a cross join account_roles g where employee_id=${p.id} and g.account_id=${id}`);
    const priorRows=preserved();
    check(priorRows && previous===state+'|0|1|0','account fixture');
    if(state==='PENDING_ACTIVATION') {
      await rollback('ONBOARDING_CANCELLED',()=>close(owner,detail,{},409));
      check(previous===outcome() && !(await get(owner,p.id)).onboardingClosedAt,'account rollback');
    }
    const closed=await close(owner,detail);
    check(closed.onboardingClosedAt && !closed.actualJoinDate && closed.status==='PENDING_ONBOARDING'
      && closed.companyEmail===detail.companyEmail && closed.employeeCode===detail.employeeCode
      && !closed.actions.some(x=>x!=='EDIT_PROFILE') && priorRows===preserved()
      && outcome()==='DISABLED|1|0|1','preserve grant and assignment, revoke tokens and session');
    await join(owner,closed,{},409);
    await close(owner,closed,{},409);
    check(sql(`select count(*) from employee_history where employee_id=${p.id} and action='ONBOARDING_CANCELLED'
      and reason='Synthetic closure' and evidence_asset_id=9000 and actor_username='onboardfixture'`)==='1','closure audit');
  }
  console.log('PASS linked email, grant preservation, account disable, token revocation, audit and rollback');
}
// Real Chrome against the isolated API and Vite origins only. Never record request bodies.
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
async function until(fn, label) {
  const end = Date.now() + 14000;
  while (!await fn()) { check(Date.now() < end, 'Timeout: ' + label); await sleep(80); }
}
async function browserTests() {
  const dir = lab + '/chrome-' + Date.now();
  fs.mkdirSync(dir);
  console.log('Chrome evidence '+dir);
  const profile = dir + '/profile';
  const chrome = cp.spawn(process.env.EMP02_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe',
    ['--headless=new','--incognito','--no-first-run','--disable-background-networking','--disable-sync',
      '--remote-debugging-port=0','--user-data-dir='+profile,'about:blank'],
    { stdio:'ignore', windowsHide:true, env: { SystemRoot:process.env.SystemRoot, TEMP:lab, TMP:lab, LOCALAPPDATA:process.env.LOCALAPPDATA } });
  let ws, id = 0, errors = 0;
  const pending = new Map(), network = [];
  function call(method, params = {}) {
    return new Promise((resolve,reject) => {
      const timer = setTimeout(() => reject(Error('CDP timeout '+method)),15000);
      pending.set(++id, { resolve,reject,timer,method });
      ws.send(JSON.stringify({ id,method,params }));
    });
  }
  async function evaluate(expression) {
    const r = await call('Runtime.evaluate', { expression, awaitPromise:true, returnByValue:true });
    check(!r.exceptionDetails, 'Browser evaluation');
    return r.result.value;
  }
  const wait = expr => until(() => evaluate(expr), expr);
  const has = text => wait('document.body.innerText.includes('+JSON.stringify(text)+')');
  const exists = selector => wait('!!document.querySelector('+JSON.stringify(selector)+')');
  async function go(route) {
    await call('Page.navigate',{url:ui+route});
    await wait('document.readyState === "complete" && location.origin === '+JSON.stringify(ui));
  }
  async function click(selector) {
    await exists(selector);
    await evaluate('document.querySelector('+JSON.stringify(selector)+').click()');
  }
  async function fill(selector, value) {
    await exists(selector);
    await evaluate(`(() => {
      const e = document.querySelector(${JSON.stringify(selector)});
      Object.getOwnPropertyDescriptor(Object.getPrototypeOf(e),"value").set.call(e,${JSON.stringify(value)});
      e.dispatchEvent(new Event(e.tagName==="SELECT" ? "change" : "input",{bubbles:true}));
    })()`);
  }
  async function shot(name) {
    await sleep(150);
    check(await evaluate('document.documentElement.scrollWidth <= innerWidth + 1'), 'viewport overflow '+name);
    const r = await call('Page.captureScreenshot',{ format:'png',captureBeyondViewport:!name.includes('dialog') });
    fs.writeFileSync(dir+'/'+name+'.png', Buffer.from(r.data,'base64'));
  }
  const resize = (width,height) => call('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:width<500});
  async function signIn(user) {
    await call('Storage.clearDataForOrigin',{origin:ui,storageTypes:'local_storage'});
    await go('/employees');
    await exists('.login-form');
    check(await evaluate('location.origin')===ui,'login origin');
    await fill('[name=username]',username(user));
    await fill('[name=password]',password);
    await click('.login-form button[type=submit]');
    await exists('.employee-directory tbody');
  }
  try {
    await until(()=>fs.existsSync(profile+'/DevToolsActivePort'),'Chrome startup');
    const port = parseInt(fs.readFileSync(profile+'/DevToolsActivePort','utf8'),10);
    const tabs = await (await fetch('http://127.0.0.1:'+port+'/json/list')).json();
    ws = new WebSocket(tabs.find(t => t.type==='page').webSocketDebuggerUrl);
    ws.onmessage = event => {
      const item = JSON.parse(event.data), p = pending.get(item.id);
      if (p) {
        pending.delete(item.id); clearTimeout(p.timer);
        // Navigation may cancel a paused subrequest before Chrome receives continueRequest.
        if (item.error?.code === -32602 && p.method === 'Fetch.continueRequest'
          && /invalid interceptionid|invalid requestid/i.test(item.error.message)) p.resolve();
        else if (item.error) p.reject(Error('CDP error '+p.method+' '+item.error.code));
        else p.resolve(item.result);
      }
      if (item.method==='Runtime.exceptionThrown') errors++;
      if (item.method==='Network.responseReceived') {
        const r = item.params.response, u = new URL(r.url);
        if (u.origin === api) network.push([u.pathname,r.status]);
      }
      if (item.method==='Fetch.requestPaused') {
        const { requestId, request:r }=item.params, u=new URL(r.url);
        const allowed = [api,ui].includes(u.origin) && (['OPTIONS','GET','HEAD'].includes(r.method)
          || (u.origin===api && r.method==='POST'
            && /^\/api\/(auth\/login|employees(\/\d+\/(confirm-join|cancel-onboarding))?)$/.test(u.pathname)));
        if (!allowed) errors++;
        void (allowed ? call('Fetch.continueRequest',{requestId}) : call('Fetch.failRequest',{requestId,errorReason:'BlockedByClient'}))
          .catch(() => { errors++; });
      }
    };
    await new Promise(resolve=>{ ws.onopen=resolve; });
    for (const domain of ['Page','Network','Runtime','Fetch']) await call(domain+'.enable');
    await resize(1440,960);
    const owner=await login(0);
    await signIn(0);
    const add='a[href="/employees/new"]', submit='.employee-add button[type=submit]';
    const confirm='.onboarding .button-primary', cancel='.onboarding .button-secondary';
    const decide='.modal-form button[type=submit]';
    const set=(k,v)=>fill('[name='+k+']',String(v));
    await click(add);
    await exists('.employee-add');
    await has('Thông tin công việc');
    check(await evaluate('document.querySelector("[name=teamId]").disabled && !document.querySelector("[name=employeeCode],[name=companyEmail]")'),'dependent input');
    await set('departmentId',802);
    await exists('[name=teamId] option[value="804"]');
    await set('teamId',804);
    await set('departmentId',801);
    await exists('[name=teamId] option[value="801"]');
    check(await evaluate('document.querySelector("[name=teamId]").value==="" && !document.querySelector(\'[name=teamId] option[value="804"]\')'),'team reset');
    const data=input({firstName:'Thử',lastName:'Nghiệm',hireDate:yesterday});
    for(const [k,v] of Object.entries(data)) if(k!=='departmentId') await set(k,v);
    await set('dateOfBirth',today);
    await click(submit);
    await has('Ngày sinh phải trước');
    await set('dateOfBirth',data.dateOfBirth);
    await shot('01-create');
    await click(submit);
    await has('Đã tạo hồ sơ nhân viên.');
    await exists(confirm);
    const id=Number((await evaluate('location.pathname')).split('/').pop());
    const p=await get(owner,id);
    await has(p.employeeCode);
    await has(p.companyEmail);
    check(!(await evaluate('JSON.stringify([localStorage,sessionStorage,history.state,document.body.innerText])')).includes(data.cccdNumber),'CCCD in browser');
    await shot('02-pending');
    await click(confirm);
    await set('actualJoinDate',today);
    await wait('document.querySelector("[name=reason]").required && document.querySelector("[name=evidenceAssetId]").required');
    await click(decide);
    check(await evaluate('!document.querySelector(".modal-form").checkValidity()'),'late reason required');
    await set('reason','Đã kiểm tra ngày nhận việc thực tế');
    await set('evidenceAssetId',9000);
    await update(owner,p,{phone:'555'});
    await click(decide);
    await has('Tải lại hồ sơ');
    await shot('03-dialog-stale');
    await click('.modal-footer .button-primary');
    await wait('!document.querySelector(".modal-form")');
    await click(confirm);
    await set('actualJoinDate',today);
    await set('reason','Đã đối chiếu minh chứng');
    await set('evidenceAssetId',9000);
    await click(decide);
    await has('Đã xác nhận ngày nhận việc thực tế.');
    check(await evaluate('!document.querySelector(".onboarding")'),'joined actions');
    await shot('04-active');
    await click('a[href="/employees/'+id+'/edit"]');
    await exists('.employee-edit');
    check(await evaluate('!document.querySelector("[name=teamId]") && !document.querySelector("[name=cccdNumber]").value'),'edit boundaries');
    console.log('PASS Chrome create, validation, identity, stale feedback, reload, join and profile');

    const target=(await create(owner,input())).employee;
    await resize(390,844);
    await go('/employees/new');
    await exists('.employee-add');
    await shot('05-mobile-create');
    await go('/employees/'+target.id);
    await click(cancel);
    await click(decide);
    check(await evaluate('!document.querySelector(".modal-form").checkValidity()'),'closure reason required');
    await set('reason','Đã xác minh không đến nhận việc');
    await set('evidenceAssetId',9001);
    await click(decide);
    await exists('.modal-form .field-error');
    await shot('06a-dialog-mobile-error');
    await set('evidenceAssetId',9000);
    await wait('!document.querySelector(".modal-form .field-error")');
    await shot('06-dialog-mobile');
    await click(decide);
    await has('Đã kết thúc tiếp nhận lúc');
    check(await evaluate('!document.querySelector(".onboarding button")'),'closed actions');
    await shot('07-mobile-closed');
    console.log('PASS Chrome mobile form, invalid evidence, cancellation and closed state');

    await resize(1366,900);
    await signIn(5);
    check(await evaluate('!document.querySelector(\'a[href="/employees/new"]\')'),'read-only create');
    const visible=(await create(owner,input())).employee;
    await go('/employees/'+visible.id);
    await exists('.onboarding');
    check(await evaluate('!document.querySelector(".onboarding button")'),'read-only onboarding');
    await shot('08-reader');
    await go('/employees/new');
    await wait('location.pathname!=="/employees/new" || document.body.innerText.includes("quyền") || document.body.innerText.includes("Hạn chế")');
    check(await evaluate('!document.querySelector(".employee-add")'),'direct create route');
    await signIn(1);
    await click(add);
    await set('departmentId',801);
    await exists('[name=teamId] option[value="801"]');
    await set('teamId',801);
    await set('employeeTypeCode','REGULAR');
    await has('Bạn chưa có quyền cấp tài khoản');
    check(await evaluate('document.querySelector("[name=teamId]").options.length===2 && document.querySelector("[name=departmentId]").options.length===2 && document.querySelector(".employee-add button[type=submit]").disabled'),'location scope');
    await shot('09-team');
    check(!errors && !network.some(([,s])=>s>=500) && network.some(([u,s])=>u==='/api/employees' && s===201)
      && network.some(([u,s])=>u.endsWith('/confirm-join') && s===409)
      && network.some(([u,s])=>u.endsWith('/confirm-join') && s===200)
      && network.some(([u,s])=>u.endsWith('/cancel-onboarding') && s===200),'CDP errors or missing command');
    console.log('PASS Chrome read-only detail, route guard, scoped selectors, provisioning gate, no runtime exceptions');
  } catch(error) {
    if(ws?.readyState===1) await shot('failed').catch(()=>{});
    throw error;
  } finally {
    if (ws?.readyState === 1) {
      await call('Browser.close').catch(()=>{});
      ws.close();
    } else chrome.kill();
  }
}
async function main() {
  if (!process.argv.includes('--browser-only')) await apiTests();
  if (!process.argv.includes('--api-only')) await browserTests();
}
main().catch(error => { console.error(error.message); process.exitCode = 1; });
