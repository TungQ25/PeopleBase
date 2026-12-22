const assert=require('node:assert/strict');
const {sql,login,tokens,draft,cmd,actions,decision,submit,move,team,get}=require('./life02-acceptance.cjs');
const browser=require('./life01-browser.cjs');
async function run({signIn,resize,go,click,fill,exists,has,wait,shot,evaluate,network}) {
  sql('select 1');
  for(const n of [0,7,4])tokens.set(n,await login(n));
  const [minor,major,cancel,reject,stale]=await Promise.all([
    draft([team],9108),draft([move],9109),draft([team]),draft([team]),draft([team],9110)
  ]);
  const button=verb=>'[data-command="'+verb+'"]';
  const confirm='.pc-confirm button[type=submit]';
  const path=r=>'/personnel-changes/'+r.entry.id;
  async function act(verb,reason) {
    await click(button(verb));
    await exists(confirm);
    if(reason) {
      assert(await evaluate('document.querySelector(".pc-confirm button[type=submit]").disabled'));
      await fill('.pc-confirm textarea',reason);
    }
    await shot('dialog-'+verb+'-'+network.length);
    await click(confirm);
    await wait('!document.querySelector(".pc-confirm")');
  }
  async function queue(r,visible=true){
    await go('/my-tasks?search='+r.entry.code);
    if(!visible){
      await has('Không có công việc phù hợp');
      assert(!await evaluate('document.querySelector(".pc-task") !== null'));
      return;
    }
    await exists('.pc-task-preview a');
    assert.equal(await evaluate('document.querySelectorAll(".pc-task").length'),1);
    assert.equal(await evaluate('document.querySelector(".pc-task-preview a").pathname'),path(r));
    await shot('inbox-'+r.entry.id);
    await click('.pc-task-preview a');await exists(button('approve'));
  }
  await signIn(7);
  for(const r of [minor,major]){
    await go(path(r));await act('submit');await exists('.pc-PENDING');
    await exists(button('cancel'));assert(!await evaluate('!!document.querySelector("[data-command=approve]")'));
  }
  await go(path(cancel));await act('cancel','Synthetic Chrome cancel');await exists('.pc-CANCELLED');
  await has('Synthetic Chrome cancel');
  await submit(reject);await submit(stale);
  await signIn(5);await queue(major,false);
  await queue(minor);await act('approve');await exists('.pc-APPROVED');
  await queue(minor,false);
  await queue(reject);await act('reject','Synthetic Chrome reject');await exists('.pc-REJECTED');await has('Synthetic Chrome reject');
  await queue(stale);
  await click(button('approve'));await exists(confirm);
  await cmd(4,stale.entry.id,'approve',decision(await actions(4,stale.entry.id)));
  await click(confirm);await exists('.pc-confirm .alert button');await shot('dialog-stale');
  await click('.pc-confirm .alert button');await exists('.pc-APPROVED');
  assert(network.some(([url,status])=>url==='/api'+path(stale)+'/approve'&&status===409));
  await signIn(12);await queue(major,false);
  await signIn(4);await queue(major);await act('approve');
  await has('Bước hiện tại 2');
  await signIn(12);await resize(390,844);await queue(major);
  await act('approve');await exists('.pc-APPROVED');await shot('major-final');
  const approved=await get(major.entry.id);
  assert.equal(approved.steps.length,2);assert.equal(approved.entry.appliedAt,null);
  for(const verb of ['submit','cancel','approve','reject'])
    assert(network.some(([url,status])=>url.endsWith('/'+verb)&&status===200));
  console.log('PASS Chrome UI-25 submit, approve, reject, cancel, required reasons, stale 409 and reload');
  console.log('PASS UI-03 scoped search, preview, destination, exclusion, Major sequence and mobile');
}
browser(run).catch(e=>{console.error(e.stack);process.exitCode=1});
