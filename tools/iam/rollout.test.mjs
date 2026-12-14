import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {template,buildPlan,applyPlan,rollbackPlan,rollback,RolloutError,developmentSnapshot} from './rollout.mjs';
const clone=value=>structuredClone(value);
test('BASE-01 initialized four Roles and expanded catalog are a pure approved41 no-op',async()=>{
 const manifest=JSON.parse(readFileSync(new URL('./default-role-initialization.v1.json',import.meta.url)));
 assert.equal(manifest.permissionTemplate,template.id);
 assert.equal(manifest.roles.length,4);
 const s=initial();
 s.levels=template.levels.map(l=>({...s.levels.find(x=>x.code===l.level),permissions:l.grants.map(({permission,scope,mandatory})=>({permission,scope,mandatory}))}));
 s.roles=manifest.roles.map((r,i)=>({...r,id:i+1,description:null,version:0,revision:'seed-'+i,permissions:template.roles.find(t=>t.code===r.code)?.permissions??[]}));
 for(const r of s.roles){assert.equal(r.permissions.length,r.permissionCount);if(!r.active)assert.deepEqual(r.permissions,[]);}
 s.catalog.push(...['manage_schedule','manage_calendar','manage_cycle','manage_assignment','manage_assignment_protected','repair_cycle_configuration','repair_cycle_configuration_protected','preview_schedule','preview_schedule_protected'].map(action=>({code:'attendance.'+action,active:true})));
 const before=clone(s),api=new MemoryApi(s),plan=buildPlan(s);
 assert.equal(s.catalog.length,70);assert.deepEqual(plan.operations,[]);assert.deepEqual(plan.conflicts,[]);assert.deepEqual(plan.notes,[]);
 const receipt=await applyPlan(api,plan,'Verify seeded no-op');assert.deepEqual(receipt.entries,[]);assert.deepEqual(api.writes,[]);assert.deepEqual(s,before);
});
test('Expanded Attendance catalog keeps the approved 41 cells and the exact Docker additive plan',()=>{
 const s=initial();s.roles=[];
 for(const l of s.levels)l.permissions=template.levels.find(t=>t.level===l.code).grants.filter(g=>g.basis==='BASELINE_V3').map(({permission,scope,mandatory})=>({permission,scope,mandatory}));
 const attendance=['manage_schedule','manage_calendar','manage_cycle','manage_assignment','manage_assignment_protected','repair_cycle_configuration','repair_cycle_configuration_protected','preview_schedule','preview_schedule_protected'].map(action=>'attendance.'+action);
 s.catalog.push(...attendance.map(code=>({code,active:true})));
 const before=clone(s),plan=buildPlan(s);
 assert.deepEqual(s,before);assert.equal(s.catalog.length,70);assert.equal(plan.conflicts.length,0);
 assert.deepEqual(plan.operations.map(op=>[op.kind,op.code,op.additions.length]),[['LEVEL','CEO',2],['ROLE','HR_SPECIALIST',9],['ROLE','HR_MANAGER',20]]);
 assert.equal(plan.operations.reduce((count,op)=>count+op.additions.length,0),31);
 for(const op of plan.operations){const codes=op.additions.map(g=>typeof g==='string'?g:g.permission);assert(!codes.some(code=>attendance.includes(code)));}
 assert.equal(template.levels.reduce((n,l)=>n+l.grants.length,0)+template.roles.reduce((n,r)=>n+r.permissions.length,0),41);
});
const matrix=JSON.parse(readFileSync(new URL('./default-permission-matrix.v1.json',import.meta.url)));
function initial(){return {mode:'LIVE_API',apiBase:'http://fixture.test',actorId:1,catalog:matrix.catalog.map(code=>({code,active:true})),levels:template.levels.map(l=>({code:l.level,revision:'level-0',allowedScopes:matrix.sources.find(s=>s.id===l.level).allowedScopes,permissions:l.grants.filter(g=>g.mandatory).map(g=>({permission:g.permission,scope:g.scope,mandatory:g.mandatory}))})),roles:[{id:4,code:'HR_SPECIALIST',name:'Existing delegated HR',description:'Preserve metadata',scope:'ORGANIZATION',active:true,permissions:['employee.view'],version:0,revision:'role-0'},{id:5,code:'CUSTOM_DELEGATE',name:'Custom',description:null,scope:'TEAM',active:true,permissions:['role.assign'],version:3,revision:'custom-3'}]};}
class MemoryApi {
 constructor(state=initial()){this.state=clone(state);this.state.writeAccess??={roleCreate:true,roles:Object.fromEntries(this.state.roles.map(r=>[r.code,true])),permissions:matrix.catalog,levels:Object.fromEntries(this.state.levels.map(l=>[l.code,{canConfigure:true,permissions:matrix.catalog}]))};this.base=this.state.apiBase;this.writes=[];this.audit=[];this.failAt=-1;}
 async snapshot(){for(const r of this.state.roles)if(!Object.hasOwn(this.state.writeAccess.roles,r.code))this.state.writeAccess.roles[r.code]=true;return clone(this.state);}
 async write(op,reason){if(this.writes.length===this.failAt)throw new RolloutError('Simulated server rejection',409);this.writes.push(clone(op));this.audit.push(reason);if(op.kind==='ROLE'){let r=this.state.roles.find(r=>r.code===op.code);if(!r){r={id:20,version:-1,...clone(op.after)};this.state.roles.push(r);}else Object.assign(r,clone(op.after));r.version++;r.revision='role-'+r.version;return clone(r);}const l=this.state.levels.find(l=>l.code===op.code);l.permissions.push(...op.additions.map(({permission,scope,mandatory})=>({permission,scope,mandatory})));l.revision+='x';return {revision:l.revision};}
 async restore(op,reason){this.audit.push(reason);if(op.kind==='ROLE'){const r=this.state.roles.find(r=>r.code===op.code);Object.assign(r,clone(op.before??{...r,permissions:[]}));r.version=op.current.version+1;r.revision='rollback-'+r.version;return clone(r);}else{const l=this.state.levels.find(l=>l.code===op.code);l.permissions=l.permissions.filter(p=>!op.additions.some(g=>g.permission===p.permission));l.revision+='rollback';return {revision:l.revision};}}
}
test('Every catalog/source cell has an explicit disposition and executable template contains only approved grants',()=>{
 assert.equal(matrix.catalog.length,61);assert.equal(matrix.sources.length,8);for(const s of matrix.sources){assert.equal(s.entries.length,61);assert.deepEqual([...s.entries.map(e=>e.permission)].sort(),matrix.catalog);for(const e of s.entries)assert(['APPROVED','PROPOSED','UNRESOLVED','NOT_GRANTED'].includes(e.status));}
 for(const r of template.roles){assert(['HR_SPECIALIST','HR_MANAGER'].includes(r.code));assert.equal(r.scope,'ORGANIZATION');for(const denied of ['account.manage_protected','account.reset_password','role.assign','role.configure','management_level.configure','employee.view_protected','employee.update_protected'])assert(!r.permissions.includes(denied));}
 assert.equal(template.roles.find(r=>r.code==='HR_SPECIALIST').permissions.length,9);assert.equal(template.roles.find(r=>r.code==='HR_MANAGER').permissions.length,20);
});
test('IAM-02 executable template equals all 41 approved cells, with exact Owner bundles and mandatory SELF',()=>{
 const shared=['employee.view','employee.create','employee.update','employee.confirm_join','employee.cancel_onboarding','organization.view'];
 const specialist=['account.view','account.provision','account.resend_activation',...shared].sort();
 const manager=[...specialist,'account.lock','account.unlock','account.disable','account.revoke_sessions','role.view','department.create','department.update','position.create','position.update','team.create','team.update'].sort();
 assert.deepEqual(template.roles.map(r=>r.code),['HR_SPECIALIST','HR_MANAGER']);
 assert.deepEqual(template.roles[0].permissions,specialist);assert.deepEqual(template.roles[1].permissions,manager);
 const approved=matrix.sources.flatMap(s=>s.entries.filter(e=>e.status==='APPROVED').flatMap(e=>e.scopes.map(scope=>`${s.id}:${e.permission}:${scope}:${!!e.mandatory}`))).sort();
 const executable=[...template.levels.flatMap(l=>l.grants.map(g=>`${l.level}:${g.permission}:${g.scope}:${g.mandatory}`)),...template.roles.flatMap(r=>r.permissions.map(p=>`${r.code}:${p}:${r.scope}:false`))].sort();
 assert.equal(approved.length,41);assert.deepEqual(executable,approved);assert.equal(template.levels.reduce((n,l)=>n+l.grants.length,0),12);
 for(const l of template.levels)assert.deepEqual(l.grants.filter(g=>g.mandatory).map(g=>[g.permission,g.scope]).sort(),[['employee.update_self','SELF'],['employee.view_self','SELF']]);
 assert.deepEqual(template.levels.find(l=>l.level==='CEO').grants.filter(g=>!g.mandatory).map(g=>[g.permission,g.scope]).sort(),[['employee.view','ORGANIZATION'],['organization.view','ORGANIZATION']]);
 assert.deepEqual(Object.fromEntries(['APPROVED','PROPOSED','UNRESOLVED','NOT_GRANTED'].map(status=>[status,matrix.sources.flatMap(s=>s.entries).filter(e=>e.status===status).length])),{APPROVED:41,PROPOSED:27,UNRESOLVED:76,NOT_GRANTED:344});
});
test('Dry-run is additive and pure; custom metadata, grants and standalone custom roles are preserved',()=>{
 const s=initial(),before=clone(s),plan=buildPlan(s);assert.deepEqual(s,before);assert.equal(plan.operations.length,5);assert.equal(plan.conflicts.length,0);
 const hr=plan.operations.find(o=>o.code==='HR_SPECIALIST');assert(hr.after.permissions.includes('employee.view'));assert.equal(hr.after.name,'Existing delegated HR');assert.equal(hr.after.description,'Preserve metadata');assert(!plan.operations.some(o=>o.code==='CUSTOM_DELEGATE'));assert(plan.operations.every(o=>o.kind!=='ACCOUNT'&&o.kind!=='GRANT'));
});
test('Accepted ten-link baseline and absent HR Roles yield three operations and exactly 31 additions',()=>{
 const s=initial();s.roles=[];for(const l of s.levels)l.permissions=template.levels.find(t=>t.level===l.code).grants.filter(g=>g.basis==='BASELINE_V3').map(({permission,scope,mandatory})=>({permission,scope,mandatory}));
 const plan=buildPlan(s);assert.equal(plan.conflicts.length,0);assert.deepEqual(plan.operations.map(o=>[o.kind,o.code,o.additions.length]),[['LEVEL','CEO',2],['ROLE','HR_SPECIALIST',9],['ROLE','HR_MANAGER',20]]);
 assert.equal(plan.operations.reduce((n,o)=>n+o.additions.length,0),31);assert.equal(s.levels.reduce((n,l)=>n+l.permissions.length,0),10);
});
test('Missing mandatory, inactive required catalog, inactive Role and scope drift block preflight without writes',async()=>{
 for(const modify of [s=>s.levels[0].permissions.pop(),s=>s.catalog.find(p=>p.code==='account.view').active=false,s=>s.catalog.find(p=>p.code==='employee.create').active=false,s=>s.roles[0].active=false,s=>s.roles[0].scope='SELF',s=>s.levels.find(l=>l.code==='TEAM_MANAGER').permissions.push({permission:'employee.view',scope:'SELF',mandatory:false}),s=>s.levels.find(l=>l.code==='CEO').permissions.push({permission:'organization.view',scope:'SELF',mandatory:false})]){const s=initial();modify(s);const api=new MemoryApi(s),p=buildPlan(s);assert(p.conflicts.length);await assert.rejects(applyPlan(api,p,'Do not mutate'));assert.equal(api.writes.length,0);}
});
test('Tampered or offline review plans and absent/oversized reasons never authorize writes',async()=>{
 const api=new MemoryApi(),p=buildPlan(await api.snapshot()),changed=clone(p);changed.operations.find(o=>o.code==='HR_SPECIALIST').after.permissions.push('account.reset_password');await assert.rejects(applyPlan(api,changed,'Tampered'));
 for(const reason of ['', ' ', 'x'.repeat(2000)])await assert.rejects(applyPlan(api,p,reason));assert.equal(api.writes.length,0);
 const off={readOnly:'on',isolation:'repeatable read',catalog:api.state.catalog,roles:[],levelLinks:template.levels.flatMap(l=>l.grants.map(g=>({management_level:l.level,code:g.permission,scope:g.scope,mandatory:g.mandatory})))};const offline=buildPlan(developmentSnapshot(off));await assert.rejects(applyPlan(api,offline,'No development writes'));
});
test('Apply and replay are idempotent, preserve non-template permissions and emit audit reasons',async()=>{
 const api=new MemoryApi(),plan=buildPlan(await api.snapshot());const receipt=await applyPlan(api,plan,'Approved fixture');assert.equal(receipt.status,'APPLIED');assert.equal(receipt.entries.length,5);assert(api.audit.every(r=>r.startsWith('IAM-01 apply ')));
 assert(api.state.roles.find(r=>r.code==='HR_SPECIALIST').permissions.includes('employee.view'));const count=api.writes.length;const replay=await applyPlan(api,plan,'Replay');assert.equal(replay.entries.length,0);assert.equal(api.writes.length,count);assert.equal(buildPlan(await api.snapshot()).operations.length,0);
});
test('NOT_GRANTED preserves pre-existing legitimate reset and protected Employee delegation through apply/rollback',async()=>{const state=initial(),delegated=['account.reset_password','employee.view_protected','employee.update_protected'];state.roles[0].permissions.push(...delegated);const api=new MemoryApi(state),receipt=await applyPlan(api,buildPlan(await api.snapshot()),'Preserve existing delegation');for(const p of delegated)assert(api.state.roles.find(r=>r.code==='HR_SPECIALIST').permissions.includes(p));const plan=await rollbackPlan(api,receipt);await rollback(api,receipt,plan,'Restore only template delta');assert.deepEqual(api.state.roles.find(r=>r.code==='HR_SPECIALIST').permissions.slice().sort(),['employee.view',...delegated].sort());});
test('IAM-01 plans and receipts cannot authorize a changed IAM-02 executable template',async()=>{const api=new MemoryApi(),old=buildPlan(await api.snapshot());old.templateId='IAM-01/approved-defaults-v1';await assert.rejects(applyPlan(api,old,'Old policy plan'),/Plan\/template mismatch/);assert.equal(api.writes.length,0);await assert.rejects(rollbackPlan(api,{schemaVersion:1,templateId:old.templateId,templateHash:old.templateHash,entries:[]}),/Receipt\/template mismatch/);});
test('All-object stale preflight prevents earlier unrelated operations from committing',async()=>{
 const api=new MemoryApi(),plan=buildPlan(await api.snapshot());api.state.roles[0].revision='concurrent';await assert.rejects(applyPlan(api,plan,'Stale'),e=>e.status===409);assert.equal(api.writes.length,0);
});
test('Reviewed object ID and optimistic version must match the live Role before any write',async()=>{for(const change of [r=>r.id++,r=>r.version++]){const api=new MemoryApi(),snapshot=await api.snapshot();change(snapshot.roles[0]);const plan=buildPlan(snapshot);await assert.rejects(applyPlan(api,plan,'Object identity mismatch'),e=>e.status===409);assert.equal(api.writes.length,0);}});
test('Read capability does not imply configure authority, and preflight rejects missing write affordances',async()=>{const api=new MemoryApi();api.state.writeAccess.roleCreate=false;const p=buildPlan(await api.snapshot());await assert.rejects(applyPlan(api,p,'Read only'),e=>e.status===403);assert.equal(api.writes.length,0);});
test('A later API conflict leaves a durable partial receipt; rollback only restores committed deltas',async()=>{
 const api=new MemoryApi(),plan=buildPlan(await api.snapshot());api.failAt=1;let receipt;await assert.rejects(applyPlan(api,plan,'Conflict after one API commit',r=>{receipt=clone(r);}));assert.equal(receipt.status,'PARTIAL_OR_FAILED');assert.deepEqual(receipt.entries.map(e=>e.status),['COMMITTED','REJECTED']);
 const p=await rollbackPlan(api,receipt);assert.equal(p.operations.length,1);await rollback(api,receipt,p,'Restore partial');assert.equal(api.state.levels.find(l=>l.code==='TEAM_MANAGER').permissions.length,2);
});
test('Rollback preserves delegation, keeps new Role identity with empty permissions, audits, and is idempotent',async()=>{
 const api=new MemoryApi(),receipt=await applyPlan(api,buildPlan(await api.snapshot()),'Fixture');const plan=await rollbackPlan(api,receipt);assert.equal(plan.conflicts.length,0);assert(plan.operations.some(o=>o.residualCreatedRole));const result=await rollback(api,receipt,plan,'Verified restoration');assert.equal(result.status,'ROLLED_BACK');
 assert.deepEqual(api.state.roles.find(r=>r.code==='HR_SPECIALIST').permissions,['employee.view']);assert.deepEqual(api.state.roles.find(r=>r.code==='HR_MANAGER').permissions,[]);assert.equal(api.state.roles.find(r=>r.code==='HR_MANAGER').active,true);assert.deepEqual(api.state.roles.find(r=>r.code==='CUSTOM_DELEGATE'),initial().roles[1]);assert.equal((await rollbackPlan(api,receipt)).operations.length,0);assert(api.audit.some(r=>r.startsWith('IAM-01 rollback ')));
});
test('Rollback cannot overwrite later configuration or uncertain API outcomes',async()=>{
 const api=new MemoryApi(),receipt=await applyPlan(api,buildPlan(await api.snapshot()),'Fixture');api.state.roles.find(r=>r.code==='HR_SPECIALIST').revision='external';const p=await rollbackPlan(api,receipt);assert.equal(p.conflicts.length,1);await assert.rejects(rollback(api,receipt,p,'Do not overwrite'),e=>e.status===409);
 const unknown=clone(receipt);unknown.entries[0].status='OUTCOME_UNKNOWN';await assert.rejects(rollbackPlan(api,unknown));
});
test('Rollback preflights all write affordances before removing any configuration',async()=>{const api=new MemoryApi(),receipt=await applyPlan(api,buildPlan(await api.snapshot()),'Fixture');const p=await rollbackPlan(api,receipt),count=api.audit.length;api.state.writeAccess.levels.TEAM_MANAGER.canConfigure=false;await assert.rejects(rollback(api,receipt,p,'Missing configure authority'),e=>e.status===403);assert.equal(api.audit.length,count);});
