// Fixture prerequisites only. Use a fresh local cluster and a random 64-hex lab.secret
// outside the repository. See the EMP-01 report for the isolated service configuration.
const fs = require('node:fs'), cp = require('node:child_process'), crypto = require('node:crypto');
const lab = process.env.EMP01_LAB;
check(lab && require('node:path').isAbsolute(lab), 'Expected an absolute EMP01_LAB path');
const secret = fs.readFileSync(lab + '/lab.secret', 'utf8');
check(/^[a-f0-9]{64}$/i.test(secret), 'Expected a dedicated fixture secret');
const api = 'http://127.0.0.1:18088', ui = 'http://127.0.0.1:5179';
const username = id => id ? 'member' + id + '@example.test' : 'empfixture';
const password = 'A!9' + secret;
function check(ok, label) { if (!ok) throw Error(label); }
function sql(input) {
  // Validate the target on the same connection as each statement, including the rollback probe.
  const guard = `DO $$
    BEGIN
      IF current_database() <> 'emp01' OR current_user <> 'emplab'
         OR inet_server_port() IS DISTINCT FROM 55448 OR inet_server_addr() IS DISTINCT FROM inet '127.0.0.1'
         OR NOT EXISTS (SELECT FROM user_accounts WHERE username='empfixture' AND account_type='SYSTEM_OWNER')
         OR NOT EXISTS (SELECT FROM employees WHERE id=7 AND company_email='member7@example.test')
      THEN RAISE EXCEPTION 'Expected the isolated EMP-01 fixture'; END IF;
    END $$;`;
  const r = cp.spawnSync(process.env.EMP01_PSQL || 'D:/PostgreSQL/18/bin/psql.exe',
    ['-X', '-qAt', '-w', '-h', '127.0.0.1', '-p', '55448', '-U', 'emplab', '-d', 'emp01', '-v', 'ON_ERROR_STOP=1'],
    { input: guard + '\n' + input, env: { ...process.env, PGPASSWORD: secret }, encoding: 'utf8', windowsHide: true });
  check(r.status === 0, 'Fixture SQL failed');
  return r.stdout.trim();
}
check(sql("select current_database() || ':' || inet_server_port()") === 'emp01:55448', 'fixture guard');
async function request(token, path, data, expected = 200) {
  const login = path === '/auth/login';
  const response = await fetch(api + '/api' + path, {
    redirect: 'error', method: login ? 'POST' : data ? 'PUT' : 'GET',
    headers: { 'Content-Type': 'application/json', ...(token && { Authorization: 'Bearer ' + token }) },
    body: data && JSON.stringify(data)
  });
  const result = await response.json().catch(() => null);
  if (expected === null) return response.status;
  check(response.status === expected, path.split('?')[0] + ' expected ' + expected + ', received ' + response.status);
  return result;
}
async function login(id) {
  const r = await request(null, '/auth/login', { username: username(id), password });
  check(r.accessToken && r.account.username === username(id), 'fixture login');
  return r.accessToken;
}
const get = (token, id) => request(token, '/employees/' + id);
function payload(person, changes) {
  const { firstName, lastName, dateOfBirth, gender, phone, personalEmail, address, version } = person;
  return { firstName, lastName, dateOfBirth, gender, phone, personalEmail, address, version, ...changes };
}

async function apiTests() {
  const owner = await login(0), member = await login(1), team = await login(2), department = await login(3);
  const hr = await login(4), writer = await login(9), reader = await login(10), self = await login(11);
  const list = (token, query = '') => request(token, '/employees?size=100&' + query);
  const page = await list(owner);
  check(sql("select count(*) from account_roles a join roles r on a.role_id=r.id join user_accounts u on u.id=a.account_id where u.employee_id=3 and r.code='LAB_EDIT'") === '1', 'fixture cross-scope grant');
  check(!(await get(department,7)).actions.includes('EDIT_PROFILE'), 'department view cannot lend its scope to team edit');
  check(page.total === 34 && page.items.length === 34 && page.counts.ACTIVE === 31, 'status totals');
  check(page.items.every(p => !('personalEmail' in p || 'accountId' in p || 'address' in p || 'phone' in p
    || 'dateOfBirth' in p || 'managerId' in p) && p.canEdit), 'safe projection');
  const first = await request(owner, '/employees?page=0'), last = await request(owner, '/employees?page=1');
  check(first.items.length === 25 && last.items.length === 9 &&
    JSON.stringify(first.items.concat(last.items)) === JSON.stringify(page.items), 'stable pages');
  check((await list(owner, 'search=fixture%20member8')).items[0].id === 8, 'name');
  for (const query of ['search=EMP-000007', 'search=MEMBER7%40example.test',
    'departmentId=1&teamId=1&employeeTypeCode=INTERN&status=ACTIVE&managementLevel=EMPLOYEE']) {
    const r = await list(owner, query);
    check(r.total === 1 && r.items[0].id === 7 && r.items[0].teamId === 1 && r.counts.ACTIVE === 31, 'filters and current team');
  }
  for (const q of ['search=%25', 'search=_', 'search=contact7', 'departmentId=2&teamId=1', 'teamId=3&employeeTypeCode=INTERN']) {
    check((await list(owner, q)).total === 0, 'literal wildcard / future assignment / intersection');
  }
  const resigned = (await list(owner, 'status=RESIGNED')).items[0];
  check(resigned.departmentName === null && resigned.teamId === null, 'expired assignment');
  for (const invalid of ['departmentId=0','size=0','page=-1','search='+'x'.repeat(151)]) {
    await request(owner, '/employees?' + invalid, undefined, 400);
  }
  console.log('PASS directory fields, dates, literal search, filters, totals, stable pagination');

  const t = await list(team), d = await list(department), o = await list(reader), mine = await list(self);
  check(t.total === 28 && t.units.length === 1 && t.items.every(p => p.teamName === 'Blue' && p.canEdit), 'team');
  check(d.total === 30 && d.units.length === 2 && d.items.every(p => p.departmentName === 'Engineering' && !p.canEdit), 'dept');
  check(mine.total === 1 && mine.items[0].id === 11, 'self scope');
  check(o.total === 32 && o.counts.ACTIVE === 29 && !JSON.stringify(o).includes('CONTRACTOR')
    && !o.levels.includes('CEO') && (await list(hr, 'search=Protected')).total === 0, 'protected counts, options');
  for (const [token,id] of [[hr,5],[hr,6],[reader,5],[reader,6],[team,8],[department,4],[team,9999],[writer,7],[member,1]]) {
    await request(token, '/employees/' + id, undefined, 403);
  }
  await request(member, '/employees', undefined, 403);
  const linked = await get(owner, 1), limited = await get(team, 1), seen = await get(reader, 1);
  check(linked.accountVisible && linked.accountId && linked.m3.id === 5 && linked.canViewTeam, 'authorized links');
  check(!limited.accountVisible && !limited.accountId && !limited.accountUsername && !limited.accountStatus &&
    !limited.canViewTeam && limited.m2 === null && limited.m3 === null && limited.managerId === 2, 'independent account and manager gating');
  check(!seen.actions.includes('EDIT_PROFILE') && !seen.personalEmailEditable && !seen.accountVisible, 'read only');
  const me = await get(member, 'me');
  check(me.id === 1 && !me.personalEmailEditable && !me.actions.length && me.m3 === null, 'self projection');
  await request(member, '/employees/me', { phone: me.phone, address: me.address, version: me.version, personalEmail: me.personalEmail }, 400);
  await request(member, '/employees/me', { phone: me.phone, address: me.address, version: me.version });
  console.log('PASS SELF TEAM DEPARTMENT ORGANIZATION, direct reads, protected targets, account and manager visibility');

  const before = await get(team, 7);
  check(before.personalEmailEditable && !linked.personalEmailEditable && !limited.personalEmailEditable, 'contact metadata');
  const put = (token, person, changes, status) => request(token, '/employees/' + person.id, payload(person,changes), status);
  for (const id of [5,6]) {
    const protectedPerson = await get(owner,id);
    const unchanged = await put(owner, protectedPerson, {});
    check(unchanged.version === protectedPerson.version && unchanged.actions.includes('EDIT_PROFILE'), 'protected owner no-op');
  }
  for (const [token,id] of [[hr,5],[hr,6],[team,8],[department,7],[reader,7],[member,1]]) {
    await put(token, await get(owner,id), { phone: '456' }, 403);
  }
  for (const token of [owner,team]) {
    const denied = await put(token, linked, { personalEmail: 'other@example.test' }, 400);
    check(denied.fieldErrors.personalEmail && !JSON.stringify(denied).includes('@'), 'linked no bypass');
  }
  for (const field of ['employeeCode','companyEmail','employeeTypeCode','departmentId','teamId','positionId','hireDate','status','managementLevel']) {
    await put(team, before, { [field]: 'forbidden' }, 400);
  }
  for (const [key,value] of Object.entries({firstName:' ',lastName:'x'.repeat(76),phone:'x'.repeat(21),address:'x'.repeat(501),
    dateOfBirth:'2021-01-01',personalEmail:'invalid',cccdNumber:' ',version:-1})) {
    const err = await put(team,before,{ [key]:value },400);
    check(err.fieldErrors[key], 'field validation ' + key);
  }
  check((await get(owner,7)).version === before.version, 'invalid updates did not write');
  await put(writer, await get(owner,12), { phone: String(Date.now()) }, 204);
  console.log('PASS independent write scope, protected update, allowlist, validation, linked contact, write-only HTTP 204');

  const number = crypto.randomBytes(10).toString('hex');
  const auditCount = () => Number(sql("select count(*) from employee_history where employee_id=7 and action='PROFILE_UPDATED' and actor_username='member2@example.test'"));
  const countBefore = auditCount();
  const changed = await put(team, before, { firstName: before.firstName === 'Updated' ? 'Edited' : 'Updated', personalEmail: number.slice(0,6)+'@example.test', cccdNumber: number });
  check(changed.employeeCode === before.employeeCode && changed.companyEmail === before.companyEmail &&
    changed.version === before.version+1 && changed.personalEmail !== before.personalEmail &&
    !JSON.stringify(changed).includes(number) && !JSON.stringify(changed).includes('cccd'), 'identity and privacy');
  const [cipher, hash] = sql("select encode(cccd_ciphertext,'hex'),cccd_fingerprint from employees where id=7").split('|');
  const bytes = Buffer.from(cipher,'hex');
  const derive = purpose => crypto.createHmac('sha256', Buffer.from(secret.slice(0,32))).update('PeopleBase CCCD '+purpose+' v1').digest();
  const decipher = crypto.createDecipheriv('aes-256-gcm',derive('encryption'),bytes.subarray(0,12));
  decipher.setAuthTag(bytes.subarray(-16));
  check(Buffer.concat([decipher.update(bytes.subarray(12,-16)),decipher.final()]).toString() === number &&
    crypto.createHmac('sha256',derive('equality')).update(number).digest('hex') === hash, 'encrypted round trip');
  const duplicate = await put(owner,await get(owner,8),{cccdNumber:number},409);
  check(!JSON.stringify(duplicate).includes(number) && !JSON.stringify(duplicate).includes(hash), 'safe duplicate rejection');
  await put(team,before,{phone:'567'},409);
  const race = await Promise.all(['321','654'].map(phone => put(team,changed,{phone:phone+Date.now()},null)));
  check(race.sort().join() === '200,409', 'concurrency');
  check(sql("select count(*) from employee_history where employee_id=7 and action='PROFILE_UPDATED' and actor_username='member2@example.test' and changed_fields like '%cccdNumber%'") !== '0','actor and field audit');
  check(auditCount() === countBefore + 2, 'one audit per committed change');
  const snapshot = () => sql("select version,phone,(select count(*) from employee_history where employee_id=7) from employees where id=7");
  const original = snapshot();
  sql("ALTER TABLE employee_history ADD CONSTRAINT emp01_rollback CHECK(employee_id<>7) NOT VALID");
  try {
    await put(team,await get(team,7),{phone:'789'},409);
    check(snapshot() === original, 'audit failure rollback');
  } finally { sql('ALTER TABLE employee_history DROP CONSTRAINT emp01_rollback'); }
  check(!fs.readFileSync(lab+'/server.log','utf8').includes(number), 'log privacy');
  check(sql("select count(*) from employee_history where changed_fields like '%"+number+"%'") === '0','audit privacy');
  console.log('PASS encrypted round trip, fingerprint, immutable identity, audit, stale and racing writes, rollback');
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
  const profile = dir + '/profile';
  const chrome = cp.spawn(process.env.EMP01_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe',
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
    const r = await call('Page.captureScreenshot',{ format:'png',captureBeyondViewport:name !== '06b-mobile-row' });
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
        if (u.href === 'http://127.0.0.1:18084/results') {
          // The existing contact-policy harness posts a summary. Read it locally instead.
          void call('Fetch.fulfillRequest',{requestId,responseCode:200,responseHeaders:[
            {name:'Access-Control-Allow-Origin',value:ui},{name:'Access-Control-Allow-Headers',value:'content-type'}]});
          return;
        }
        const allowed = [api,ui].includes(u.origin) && (['OPTIONS','GET','HEAD'].includes(r.method)
          || (u.origin===api && ((r.method==='POST' && u.pathname==='/api/auth/login')
          || (r.method==='PUT' && u.pathname==='/api/employees/8'))));
        if (!allowed) errors++;
        void (allowed ? call('Fetch.continueRequest',{requestId}) : call('Fetch.failRequest',{requestId,errorReason:'BlockedByClient'}))
          .catch(() => { errors++; });
      }
    };
    await new Promise(resolve=>{ ws.onopen=resolve; });
    for (const domain of ['Page','Network','Runtime','Fetch']) await call(domain+'.enable');
    await resize(1440,960);
    await signIn(0);
    await has('Trang 1 trên 2');
    await shot('01-directory');
    check(await evaluate('document.querySelector(".table-wrap").scrollWidth <= document.querySelector(".table-wrap").clientWidth + 1'),'desktop table width');
    await click('.list-summary button:last-child');
    await has('Trang 2 trên 2');
    await wait('document.querySelectorAll("tbody tr").length === 9');
    await fill('input[type=search]','EMP-000007');
    await wait('document.querySelectorAll("tbody tr").length === 1');
    await has('EMP-000007');
    await fill('input[type=search]','');
    await has('Trang 1 trên 2');
    for(const [idx,value] of ['1','1','ACTIVE','INTERN','EMPLOYEE'].entries()) {
      const selector = '.employee-filters select:nth-of-type('+(idx+1)+')';
      const n = network.length;
      await fill(selector,value);
      await until(()=>network.slice(n).some(([p,s])=>p==='/api/employees'&&s===200),'filter '+idx);
      await exists('.employee-table');
    }
    await wait('document.querySelectorAll("tbody tr").length === 1 && location.search.includes("teamId=1")');
    await shot('02-filters');
    await fill('input[type=search]','no-match');
    await has('Không tìm thấy nhân viên');
    await click('.employee-filters .button');
    await has('Trang 1 trên 2');
    console.log('PASS Chrome directory, pagination, search, 5 filters, empty and clear');
    await click('a.person-cell[href="/employees/1"]');
    await exists('.profile-hero');
    await has('Xem tài khoản');
    await shot('03-overview');
    await click('.employee-tabs button:last-child');
    await exists('.employee-work a[href="/departments/1/teams/1"]');
    await exists('.employee-work a[href="/positions/1"]');
    await has('Phân công hiện hành');
    await shot('04-work');
    await click('a[href="/employees/1/edit"]');
    await exists('.employee-edit');
    check(await evaluate('document.querySelector("[name=personalEmail]").readOnly && !document.querySelector("[name=employeeCode]")'),'linked email');
    await click('.form-footer a');
    await exists('.profile-hero');
    await go('/employees/8/edit');
    await exists('.employee-edit');
    check(await evaluate('!document.querySelector("[name=personalEmail]").readOnly'),'editable contact');
    await shot('05-edit');
    await fill('[name=firstName]','   ');
    await click('button[type=submit]');
    await exists('#error-firstName');
    await fill('[name=firstName]','Fixture');
    const owner = await login(0);
    const prior = await get(owner,8);
    await request(owner,'/employees/8',payload(prior,{phone:String(Date.now())}));
    await click('button[type=submit]');
    await has('Tải lại hồ sơ');
    await click('[role=alert] .text-button');
    await until(async () => await evaluate('document.querySelector("[name=phone]")?.value') !== prior.phone,'reloaded');
    await exists('.employee-edit');
    await fill('[name=phone]','5550123');
    await click('button[type=submit]');
    await has('Đã cập nhật hồ sơ nhân viên.');
    await exists('.profile-hero');
    check((await get(owner,8)).phone==='5550123','browser saved');
    check(await evaluate('!JSON.stringify([localStorage,sessionStorage]).includes("5550123")'),'no form storage');
    console.log('PASS Chrome detail, organization and account links, email policy, cancel, validation, stale reload, save');

    await resize(390,844);
    await go('/employees');
    await exists('.employee-table');
    await shot('06-mobile-directory');
    check(await evaluate('document.querySelector(".table-wrap").scrollWidth <= document.querySelector(".table-wrap").clientWidth + 1'),'mobile table width');
    await evaluate('document.querySelector("tbody tr").scrollIntoView({block:"center"})');
    await shot('06b-mobile-row');
    await go('/employees/1');
    await exists('.profile-hero');
    await shot('07-mobile-detail');
    await click('a[href="/employees/1/edit"]');
    await exists('.employee-edit');
    await shot('08-mobile-edit');
    await resize(1366,900);
    await signIn(10);
    await has('32 nhân viên');
    check(await evaluate('!document.querySelector(".employee-table a[href$=edit]") && !document.body.innerText.includes("Protected")'),'limited directory');
    await fill('input[type=search]','Protected');
    await has('Không tìm thấy nhân viên');
    await go('/employees/1');
    await exists('.profile-hero');
    check(await evaluate('!document.querySelector("a[href$=edit]") && !document.body.innerText.includes("Tài khoản hệ thống")'),'read-only detail');
    await shot('09-reader');
    await go('/employees/1/edit');
    await wait('location.pathname === "/dashboard" && !document.querySelector(".employee-edit")');
    await go('/employees/5');
    await exists('[role=alert]');
    check(await evaluate('!document.querySelector(".profile-hero") && !document.body.innerText.includes("ProtectedChief")'),'forbidden');
    await shot('10-denied');
    await signIn(2);
    await go('/employees/8/edit');
    await exists('[role=alert]');
    check(await evaluate('!document.querySelector(".employee-edit")'),'out-of-team direct edit');
    check(network.some(([p,s])=>p==='/api/employees/8' && s===409) &&
      network.some(([p,s])=>p==='/api/employees/5' && s===403),'real 409 and 403');
    check(!errors && !network.some(([,s])=>s>=500),'unexpected browser error');
    console.log('PASS mobile, scoped visibility, read-only, forbidden direct routes, no runtime exceptions');
    console.log('Screenshots:',dir);
    if (fs.existsSync(lab+'/frontend/tests/employeeContactPolicy.browser.html')) {
      await go('/tests/employeeContactPolicy.browser.html');
      await wait('document.querySelector("#results")?.textContent?.includes("tests")');
      const result = await evaluate('JSON.parse(document.querySelector("#results").textContent)');
      check(result.pass===9 && result.fail===0,'SEC-03 component tests');
      console.log('PASS existing contact policy component tests 9/9 (mocked boundary)');
    }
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
