const fs=require('node:fs'),cp=require('node:child_process');
const lab=process.env.LIFE01_LAB,api='http://127.0.0.1:18091',ui='http://127.0.0.1:5182';
const check=(ok,msg)=>{if(!ok)throw Error(msg)};
// Refuse to exercise commands unless the synthetic fixture is present at the dedicated local PostgreSQL endpoint.
check(lab && require('node:path').isAbsolute(lab),'LIFE01_LAB');
const marker=cp.execFileSync(process.env.LIFE01_PSQL||'D:/PostgreSQL/18/bin/psql.exe',
  ['-X','-qAt','-w','-h','127.0.0.1','-p','55451','-U','lifelab','-d','life01','-c',
   "select count(*) from employees where id=9003 and company_email='actor3@example.test' and exists(select from user_accounts where username='lifefixture' and account_type='SYSTEM_OWNER') and exists(select from flyway_schema_history where version='56' and success)"],
  {env:{...process.env,PGPASSWORD:fs.readFileSync(lab+'/lab.secret','utf8')},encoding:'utf8',windowsHide:true});
check(marker.trim()==='1','synthetic target');
const password='A!9'+fs.readFileSync(lab+'/bootstrap.secret','utf8'),username=n=>n?'actor'+n+'@example.test':'lifefixture';
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
async function until(fn, label) {
  const end = Date.now() + 14000;
  while (!await fn()) { check(Date.now() < end, 'Timeout: ' + label); await sleep(80); }
}
async function browserTests(workflow, applicationPaths=new Set()) {
  const dir = lab + '/chrome-' + Date.now();
  fs.mkdirSync(dir);
  console.log('Chrome evidence '+dir);
  const profile = dir + '/profile';
  const chrome = cp.spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',
    ['--headless=new','--incognito','--no-first-run','--disable-background-networking','--disable-sync',
      '--remote-debugging-port=0','--user-data-dir='+profile,'about:blank'],
    { stdio:'ignore', windowsHide:true, env: { SystemRoot:process.env.SystemRoot, TEMP:lab, TMP:lab, LOCALAPPDATA:process.env.LOCALAPPDATA } });
  let ws, id = 0, errors = 0;
  const pending = new Map(), network = [], sent=[];
  const methods=new Map();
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
    await go('/personnel-changes?search=PC-LAB-');
    await exists('.login-form');
    check(await evaluate('location.origin')===ui,'login origin');
    await fill('[name=username]',username(user));
    await fill('[name=password]',password);
    await click('.login-form button[type=submit]');
    if(user===3)await wait("location.pathname==='/dashboard'");else await exists('.pc-list tbody');
  }
  try {
    let endpoint;
    await until(async () => {
      try {
        const port = parseInt(fs.readFileSync(profile+'/DevToolsActivePort','utf8'),10);
        if (!Number.isInteger(port) || port < 1 || port > 65535) return false;
        const tabs = await (await fetch('http://127.0.0.1:'+port+'/json/list')).json();
        endpoint = tabs.find(t => t.type === 'page')?.webSocketDebuggerUrl;
        return !!endpoint;
      } catch (error) {
        if (['ENOENT','EBUSY','EACCES','ECONNREFUSED'].includes(error.code || error.cause?.code)) return false;
        throw error;
      }
    },'Chrome startup');
    ws = new WebSocket(endpoint);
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
      if (item.method==='Network.requestWillBeSent') methods.set(item.params.requestId,item.params.request.method);
      if (item.method==='Network.responseReceived') {
        const r = item.params.response, u = new URL(r.url);
        if (u.origin === api) network.push([u.pathname,r.status,methods.get(item.params.requestId)]);
      }
      if (item.method==='Fetch.requestPaused') {
        const { requestId, request:r }=item.params, u=new URL(r.url);
        const draft = u.origin===api && ((r.method==='POST' && u.pathname==='/api/personnel-changes') ||
          (r.method==='PATCH' && /^\/api\/personnel-changes\/\d+$/.test(u.pathname)));
        if (draft) sent.push(JSON.parse(r.postData));
        const decision = workflow && u.origin===api && r.method==='POST' &&
          /^\/api\/personnel-changes\/\d+\/(submit|approve|reject|cancel)$/.test(u.pathname);
        const application = workflow && u.origin===api && r.method==='POST' &&
          /^\/api\/personnel-changes\/\d+\/(apply|recover)$/.test(u.pathname) && applicationPaths.has(u.pathname);
        const inactive = workflow && u.origin===api && r.method==='POST' &&
          /^\/api\/temporary-inactive-requests(?:\/\d+\/(?:submit|approve|apply|return|early-return|recover))?$/.test(u.pathname)
          && applicationPaths.has(u.pathname);
        const resignation = workflow && u.origin===api && applicationPaths.has(u.pathname) &&
          ((r.method==='POST' && /^\/api\/resignation-requests(\/\d+\/(submit|approve|apply))?$/.test(u.pathname))
           || (r.method==='PATCH' && /^\/api\/resignation-requests\/\d+$/.test(u.pathname)));
        const allowed = resignation || inactive || application || decision || draft || ([api,ui].includes(u.origin) && (['OPTIONS','GET','HEAD'].includes(r.method)
          || (u.origin===api && r.method==='POST' && u.pathname==='/api/auth/login')));
        if (!allowed) errors++;
        void (allowed ? call('Fetch.continueRequest',{requestId}) : call('Fetch.failRequest',{requestId,errorReason:'BlockedByClient'}))
          .catch(() => { errors++; });
      }
    };
    await new Promise(resolve=>{ ws.onopen=resolve; });
    for (const domain of ['Page','Network','Runtime','Fetch']) await call(domain+'.enable');
    await resize(1440,960);

    if (workflow) {
      await workflow({signIn,resize,go,click,fill,exists,has,wait,shot,evaluate,network});
      check(!errors && !network.some(([,s])=>s>=500),'workflow runtime errors');
      return;
    }

    await signIn(0);
    {
      const rows=()=>evaluate('document.querySelectorAll(".pc-list tbody tr").length');
      await go('/personnel-changes?search=PC-LAB-');await exists('.pc-list tbody');check(await rows()===4,'4 rows');
      await shot('overview');
      await fill('[name=kind]','COMBINED');
      await click('.pc-filters .button-primary');
      await wait('document.querySelectorAll(".pc-list tbody tr").length===1');
      await click('.pc-list tbody a');
      await has('So sánh phân công');
      await has('Chuyển phòng ban + Thăng cấp');
      await shot('detail');
      await click('a[href="/personnel-changes/history/9003"]');
      await has('Nhiệm kỳ quản lý');
      await has('Hiện tại');
      await shot('history');
      await go('/personnel-changes/59006');await has('SOURCE_CHANGED');
      check(!await evaluate('document.body.innerText.includes("Sửa bản nháp")'),'locked issue');
      await resize(390,844);
      await go('/personnel-changes/59003');await has('So sánh phân công');await shot('mobile-detail');
      await go('/personnel-changes?search=PC-LAB-');await exists('.pc-list tbody');check(await evaluate('document.querySelector(".pc-list .table-wrap").scrollWidth <= document.querySelector(".pc-list .table-wrap").clientWidth+1'),'mobile list clipping');
      await shot('mobile');
      await go('/employees/9002'); await has('Lịch sử phân công');
      await click('a[href="/personnel-changes/history/9002"]');
      await has('Nhiệm kỳ quản lý');await shot('profile-history');
      await go('/personnel-changes?search=NoSuchActor');await has('Không có đề xuất phù hợp');await shot('empty');
      await resize(1440,960);
      await signIn(1);
      await go('/personnel-changes?search=PC-LAB-');await exists('.pc-list tbody');check(await rows()===1&&!await evaluate('document.body.innerText.includes("Tạo đề xuất")'),'team only');
      await go('/personnel-changes/59004');await has('Không tìm thấy dữ liệu trong phạm vi được xem');
      await signIn(3);
      check(!await evaluate('document.querySelector(\'a[href="/personnel-changes"]\')!==null'),'sidebar denied');
      await go('/personnel-changes/59003');await wait('location.pathname==="/dashboard"');
      check(!errors&&!network.some(([p,s])=>s>=500),'runtime errors');
      console.log('PASS actual Chrome login, scope, filter, detail, history, protected, issue, mobile and empty');
    }
    await signIn(0);
    for(const [i,kind] of ['TEAM_TRANSFER','DEPARTMENT_TRANSFER','LEVEL','COMBINED'].entries()){
      if(i===2)await resize(390,844);
      await go('/personnel-changes');await exists('.pc-list tbody');
      await click('.page-header button.button-primary');
      await exists('.pc-form select[name=employeeId]');
      await fill('.pc-form select[name=kind]',kind);
      await fill('.pc-form select[name=employeeId]','9003');
      await exists('[name=proposedEffectiveDate]');
      if(i===1||i===3) await fill('.pc-form [name=departmentId]','802');
      if(i!==2)await fill('.pc-form [name=teamId]',i===0?'802':'804');
      if(i>=2)await fill('.pc-form [name=level]','TEAM_MANAGER');
      await fill('[name=proposedEffectiveDate]',await evaluate('document.querySelector("[name=proposedEffectiveDate]").min'));
      await fill('[name=reason]','Synthetic');
      await shot('dialog-'+i);
      await click('.pc-form button[type=submit]');
      await has('So sánh phân công');
      await has('Sửa bản nháp');
      check(sent[i]?.actions.length===(i===3?2:1)&&sent[i].version===undefined,'action count');
      check(sent[i].actions[0].type===['TEAM_TRANSFER','DEPARTMENT_TRANSFER','PROMOTION','DEPARTMENT_TRANSFER'][i],'type');
    }
    const path=await evaluate('location.pathname');
    check(/^\/personnel-changes\/\d+$/.test(path),'created detail');
    await click('.page-header button.button-primary');
    await exists('.pc-form [name=reason]');
    await fill('[name=reason]','Synthetic edit');
    await click('.pc-form button[type=submit]');
    await has('Synthetic edit');
    check(sent[4].version>0 && sent[4].actions.length===2,'edit version');
    await click('.page-header button.button-primary');
    await exists('.pc-form [name=reason]');
    // A second authorized client changes this new synthetic draft, while the dialog retains its old version.
    const login=await fetch(api+'/api/auth/login',{method:'POST',redirect:'error',headers:{'Content-Type':'application/json'},
      body:JSON.stringify({username:username(0),password})});
    check(login.ok,'second client');
    const headers={Authorization:'Bearer '+(await login.json()).accessToken,'Content-Type':'application/json'};
    const other=await fetch(api+'/api'+path,{headers,redirect:'error'});
    check(other.ok,'second read');
    const newer=await fetch(api+'/api'+path,{headers,method:'PATCH',redirect:'error',
      body:JSON.stringify({...sent[4],version:(await other.json()).version,reason:'Synthetic newer'})});
    check(newer.ok,'second edit');
    await click('.pc-form button[type=submit]');
    await has('Vui lòng tải lại');
    check(await evaluate("document.querySelector('.pc-form button[type=submit]').disabled"),'stale');
    await shot('dialog-stale');
    await click('.pc-form .alert button');
    await has('Synthetic newer');
    check(!errors && !network.some(([,s])=>s>=500) && network.filter(([u,s])=>u==='/api/personnel-changes'&&s===201).length===4
      && network.some(([u,s])=>u==='/api'+path && s===409),'runtime errors or unexpected responses');
    console.log('PASS actual four draft forms, mobile, PATCH version, second client 409 and reload');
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

module.exports=browserTests;
if(require.main===module)browserTests().catch(e=>{console.error(e.message);process.exitCode=1})
