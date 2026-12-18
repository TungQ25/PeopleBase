const assert=require('node:assert/strict');
const browser=require('./life01-browser.cjs');
const {get,sql,move,team}=require('./life02-acceptance.cjs');
const {setup,approved,business,verifyApplied,blocked}=require('./life03-acceptance.cjs');
const applicationPaths=new Set();

async function run({signIn,go,exists,click,fill,has,shot,evaluate,resize,wait,network}){
  await setup();
  const preflight=process.argv.includes('--preflight');
  const employee=preflight?9202:9237;
  const existing=Number(sql("select id from workflow_requests where status='APPROVED' and target_employee_id="+employee));
  if(preflight)assert(existing>0);
  const d=existing?await get(existing):await approved(employee,[move]);
  assert.equal(d.entry.kind,'DEPARTMENT_TRANSFER');
  assert.equal(d.entry.status,'APPROVED');
  const path='/personnel-changes/'+d.entry.id;
  const code=d.entry.employee.employeeCode;
  const count=async route=>{
    await go(route);
    await exists('.org-summary .panel strong');
    const value=await evaluate('document.querySelector(".org-summary .panel strong").textContent');
    assert.match(value,/^\d+$/);
    return Number(value);
  };
  async function people(phase,group){
    await go('/employees');
    await fill('input[aria-label="Tìm nhân viên"]',code);
    await has(code);
    await wait('Array.from(document.querySelectorAll("tbody tr")).some(row=>row.innerText.includes('+JSON.stringify(code)+')&&row.innerText.includes('+JSON.stringify(group)+'))');
    await shot('directory-'+phase);
    await go('/employees/'+employee);
    await has(code);
    await has(group);
    await shot('profile-'+phase);
    await go('/personnel-changes/history/'+employee);
    await has(group);
    await has('Hiện tại');
    if(phase==='after')await has('Trước đây');
    await shot('history-'+phase);
  }
  await signIn(0);
  const before=business();
  const units=['/departments/801','/departments/801/teams/801','/departments/802','/departments/802/teams/804'];
  const initial=[];
  for(const route of units)initial.push(await count(route));
  await shot('team-before');
  await people('before','North');
  await go(path);
  await exists('.pc-APPROVED');
  await has('Hiệu lực được duyệt');
  await has('Đến ngày áp dụng');
  await shot('approved');
  assert.equal(business(),before);
  console.log('PASS pre-application UI-25, directory, UI-13, history, department/team counts',initial);
  if(preflight){
    await go('/personnel-changes/59006');
    await has('Chưa đến ngày áp dụng');
    await has('Không xác minh được đầy đủ bằng chứng phê duyệt');
    await has('Đang chặn');
    await resize(390,844);
    await shot('scheduled-mobile');
    assert.equal(business(),before);
    return;
  }

  const apply='[data-command="apply"]';
  applicationPaths.add('/api'+path+'/apply');
  await exists(apply);
  await resize(390,844);
  await click(apply);
  const confirm='.pc-confirm button[type=submit]';
  await exists(confirm);
  assert(await evaluate('document.querySelector(".pc-confirm button[type=submit]").disabled'));
  await fill('.pc-confirm textarea','Kiểm tra chuyển phòng trên dữ liệu tổng hợp');
  await shot('dialog-apply');
  await verifyApplied(d,0,[802,804,'EMPLOYEE'],async()=>{
    await click(confirm);
    await exists('.pc-APPLIED');
    await has('Kiểm tra chuyển phòng trên dữ liệu tổng hợp');
    assert(!await evaluate('!!document.querySelector("[data-command=apply]")'));
    await shot('applied-mobile');
  });
  await resize(1440,960);
  await people('after','Ops team');
  for(const [index,route] of units.entries()){
    assert.equal(await count(route),initial[index]+(index<2?-1:1));
    await shot('organization-after-'+index);
  }
  assert.equal(network.filter(([url,status,method])=>url==='/api'+path+'/apply'&&method==='POST'&&status===200).length,1);
  console.log('PASS browser Apply, receipt, current employee, history and unit deltas');

  const retryPlan=await approved(9240,[team]);
  sql('update teams set active=false where id=802');
  let retry;
  try{retry=await blocked(retryPlan,'DESTINATION_INACTIVE')}
  finally{sql('update teams set active=true where id=802')}
  applicationPaths.add('/api/personnel-changes/'+retry.entry.id+'/apply');
  await go('/personnel-changes/'+retry.entry.id);
  await click('[data-command="retry"]');
  await fill('.pc-confirm textarea','Kiểm tra áp dụng lại');
  await verifyApplied(retry,0,[801,802,'EMPLOYEE'],async()=>{
    await click(confirm);
    await exists('.pc-APPLIED');
    await has('Kiểm tra áp dụng lại');
  });
  sql("update employee_assignments set effective_from=current_date where employee_id=9239 and provenance='LIFE03'");
  const stuck=await blocked(await approved(9239,[team]),'SAME_DAY');
  const prior=business();
  applicationPaths.add('/api/personnel-changes/'+stuck.entry.id+'/recover');
  await go('/personnel-changes/'+stuck.entry.id);
  await click('[data-command="recover"]');
  await fill('.pc-confirm textarea','Hủy kế hoạch cùng ngày');
  await click(confirm);
  await exists('.pc-CANCELLED');
  await has('Hủy kế hoạch cùng ngày');
  assert.equal(prior,business());
  assert.deepEqual((await get(stuck.entry.id)).steps,stuck.steps);
  await shot('recovered');
  console.log('PASS browser retry and same-day recovery');
}

browser(run,applicationPaths).catch(error=>{console.error(error.stack);process.exitCode=1});
