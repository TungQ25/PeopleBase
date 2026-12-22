import React,{StrictMode} from 'react';
import {createRoot} from 'react-dom/client';
import App from '/src/App.tsx';
import '/src/index.css';
const realFetch=window.fetch.bind(window),key='peoplebase.session';
const account={accountId:88,username:'authz@peoplebase.test',fullName:'Verified fixture',employeeId:88,accountType:'MEMBER',status:'ACTIVE',roles:[],grants:[],lifecycleActions:[],canResendActivation:false};
const grant=(permission,scope='ORGANIZATION')=>({permission,scope,source:'FIXTURE'});
const saved=(token='fixture-old',grants=[grant('account.view')],extra={})=>({accessToken:token,tokenType:'Bearer',expiresAt:new Date(Date.now()+3600000).toISOString(),account:{...account,grants,...extra}});
let root,calls=[],handler,results=[];
const assert=(v,m)=>{if(!v)throw Error(m);};
const pause=ms=>new Promise(r=>setTimeout(r,ms));
const wait=async(fn)=>{for(let i=0;i<160;i++){if(fn())return;await pause(20);}throw Error('Expected authorization state not reached');};
const shell=()=>document.querySelector('.app-shell');
const nav=path=>document.querySelector(`.main-nav a[href="${path}"]`);
window.fetch=async(url,options={})=>{
  const request=new URL(url,location.origin),path=request.pathname,token=options.headers?.get('Authorization');
  calls.push({path,token});
  if(path==='/api/auth/me')return handler(token);
  if(path==='/api/accounts' && request.searchParams.has('page'))return Response.json({
    page:0, size:Number(request.searchParams.get('size')), total:0, items:[],
    summary:{total:0,active:0,pendingActivation:0,locked:0,disabled:0},
    filters:{roles:[],departments:[]},
  });
  if(path==='/api/accounts'||path==='/api/employees/types')return Response.json([]);
  return Response.json({message:'Fixture endpoint unavailable'},{status:404});
};
async function mount(session,work,url='/accounts'){
  root?.unmount();await pause(0);calls=[];localStorage.clear();if(session)localStorage.setItem(key,JSON.stringify(session));handler=work||(()=>Response.json(session.account));history.replaceState(null,'',url);root=createRoot(document.querySelector('#root'));root.render(<StrictMode><App/></StrictMode>);await pause(50);
}
function storage(session){if(session)localStorage.setItem(key,JSON.stringify(session));else localStorage.removeItem(key);window.dispatchEvent(new StorageEvent('storage',{key,storageArea:localStorage}));}
async function test(name,work){try{await work();results.push({name,status:'PASS'});}catch(e){results.push({name,status:'FAIL',error:e.message});}document.querySelector('#results').textContent=results.map(r=>r.status+': '+r.name).join('\n');}
await test('Anonymous route restoration retains the requested search and fragment', async () => {
  const destination = '/work-schedules?tab=shifts#catalog';
  await mount(null, undefined, destination);
  await wait(() => location.pathname === '/login');
  assert(history.state.usr.from === destination, 'Login must receive the original internal destination');
  assert(!shell(), 'Protected shell remains hidden until verification');
});
await test('Startup cache never opens a protected page before current /me grants are verified',async()=>{
  let finish;await mount(saved(),()=>new Promise(r=>finish=r));await wait(()=>finish);assert(!shell(),'Unverified shell is hidden');assert(!calls.some(c=>c.path==='/api/accounts'),'No protected request from cached grants');finish(Response.json(account));await wait(()=>location.pathname==='/dashboard'&&shell());assert(!nav('/accounts'),'Backend grants override cached privilege');
});
await test('Sidebar and Route Guard use the same grant and scope; Role names confer no privilege',async()=>{
  for(const [grants,allowed]of [[[grant('role.view','DEPARTMENT'),grant('account.view')],false],[[grant('role.view')],true],[[],false]]){
    const session=saved('fixture-matrix',grants,{roles:['HR_MANAGER'],accountType:'SYSTEM_OWNER'});await mount(session,()=>Response.json(session.account),'/access');await wait(()=>shell());assert(Boolean(nav('/access'))===allowed,'Sidebar matches permission/scope');assert((location.pathname==='/access')===allowed,'Guard matches Sidebar');assert(!document.querySelector('.main-nav a[href*="payroll"]'),'No implicit Payroll entry');
  }
});
await test('Cross-tab replacement waits for /me before displaying protected routes or cached grants',async()=>{
  let finish;await mount(saved(),t=>t==='Bearer fixture-new'?new Promise(r=>finish=r):Response.json(saved().account));await wait(()=>shell());storage(saved('fixture-new',[grant('account.view')],{accountId:99,fullName:'Unverified replacement'}));await pause(60);assert(calls.some(c=>c.path==='/api/auth/me'&&c.token==='Bearer fixture-new'),'Replacement must be verified by /me');assert(!shell(),'Replacement cannot expose protected shell while unverified');finish(Response.json({...account,accountId:99}));await wait(()=>shell()&&location.pathname==='/dashboard');assert(!nav('/accounts'),'Fresh grants control access');
});
await test('Cross-tab logout immediately closes protected routes',async()=>{
  await mount(saved());await wait(()=>shell());storage(null);await wait(()=>location.pathname==='/login'&&!shell());
});
await test('A replacement verification network error keeps cached routes closed until a successful retry',async()=>{
  let fail;await mount(saved(),t=>t==='Bearer fixture-new'?new Promise((r,j)=>fail=j):Response.json(saved().account));await wait(()=>shell());storage(saved('fixture-new'));await wait(()=>fail&&!shell());assert(!shell(),'Pending gate');fail(Error('Fixture network error'));await wait(()=>document.querySelector('[role=alert]'));assert(!shell(),'Network failure cannot authorize cache');handler=()=>Response.json(saved('fixture-new').account);document.querySelector('.app-loading button').click();await wait(()=>shell());assert(nav('/accounts'),'Retry uses verified grants');
});
await test('Late success, network failure or 401 for an old session cannot finish replacement verification',async()=>{
  for(const fault of ['success','network','401']){
    let pending=[],finish;await mount(saved(),t=>t==='Bearer fixture-new'?new Promise(r=>finish=r):new Promise((resolve,reject)=>pending.push({resolve,reject})));await wait(()=>pending.length);storage(saved('fixture-new'));await wait(()=>finish);for(const p of pending){if(fault==='network')p.reject(Error('Old fixture network'));else p.resolve(fault==='401'?Response.json({message:'Expired fixture'},{status:401}):Response.json(saved().account));}await pause(80);assert(!shell(),'Old '+fault+' cannot open replacement gate');assert(JSON.parse(localStorage.getItem(key)).accessToken==='fixture-new','Replacement survives');finish(Response.json(saved('fixture-new',[]).account));await wait(()=>shell()&&location.pathname==='/dashboard');assert(!nav('/accounts'),'No late cached privilege');
  }
});
await test('Revoked replacement session is rejected before any protected request',async()=>{
  let finish;await mount(saved(),t=>t==='Bearer fixture-new'?new Promise(r=>finish=r):Response.json(saved().account));await wait(()=>shell());const previous=calls.filter(c=>c.path==='/api/accounts').length;storage(saved('fixture-new'));await wait(()=>finish);finish(Response.json({message:'Revoked fixture'},{status:401}));await wait(()=>location.pathname==='/login'&&!shell());assert(!localStorage.getItem(key),'Revoked replacement is removed');assert(calls.filter(c=>c.path==='/api/accounts').length===previous,'No request authorized by unverified replacement');
});
await test('Same-token cross-tab cache changes are revalidated instead of trusting wider cached grants',async()=>{
  let finish;await mount(saved('fixture-old',[]),()=>Response.json(account),'/dashboard');await wait(()=>shell());handler=()=>new Promise(r=>finish=r);storage(saved());await wait(()=>finish&&!shell());assert(!shell(),'Updated cached account remains unverified');finish(Response.json(account));await wait(()=>shell());assert(!nav('/accounts'),'Backend grant set remains authoritative');
});
await test('Expiry closes the verified protected shell without granting from stale storage',async()=>{
  const session={...saved(),expiresAt:new Date(Date.now()+600).toISOString()};await mount(session,()=>Response.json(session.account));await wait(()=>shell());await wait(()=>location.pathname==='/login'&&!shell());assert(!localStorage.getItem(key),'Expired session removed');
});
const result={tests:results.length,pass:results.filter(r=>r.status==='PASS').length,fail:results.filter(r=>r.status==='FAIL').length,results};
root?.unmount();localStorage.clear();await realFetch('http://127.0.0.1:18083/results',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(result)});
