import {createHash, randomUUID} from 'node:crypto';
import {readFileSync, writeFileSync, renameSync} from 'node:fs';
import {resolve, dirname, join} from 'node:path';
import {fileURLToPath, pathToFileURL} from 'node:url';
import {parseArgs} from 'node:util';

import {includeLifecycle, guardLifecycle, lifecycleHistory, lifecycleConflicts, validLifecycleEntry} from './life06-defaults.mjs';
const isCli = process.argv[1] && pathToFileURL(resolve(process.argv[1])).href === import.meta.url;
const args = isCli ? parseArgs({allowPositionals:true,options:{life06:{type:'boolean'},url:{type:'string'},'token-env':{type:'string',default:'PEOPLEBASE_IAM_TOKEN'},out:{type:'string'},plan:{type:'string'},receipt:{type:'string'},reason:{type:'string'},'development-snapshot':{type:'string'}}}) : null;
const lifecycle = isCli ? args.values.life06 : new URL(import.meta.url).searchParams.has('life06');
const directory=dirname(fileURLToPath(import.meta.url));
export const template=JSON.parse(readFileSync(join(directory,'approved-template.v1.json'),'utf8'));
const matrix=JSON.parse(readFileSync(join(directory,'default-permission-matrix.v1.json'),'utf8'));
const sorted=values=>[...new Set(values)].sort();
const canonical=value=>JSON.stringify(value,(_,v)=>v&&typeof v==='object'&&!Array.isArray(v)?Object.fromEntries(Object.keys(v).sort().map(k=>[k,v[k]])):v);
export const hash=value=>createHash('sha256').update(canonical(value)).digest('hex');
const equal=(a,b)=>canonical(a)===canonical(b);
const identities = lifecycle ? JSON.parse(readFileSync(join(directory,'default-role-initialization.v1.json'),'utf8')).roles : null;
const previous = lifecycle ? structuredClone(template) : null;
if (lifecycle) includeLifecycle(template, matrix);
const templateHash=hash(template);
const rolePolicy=r=>({id:r.id,code:r.code,name:r.name,description:r.description??null,scope:r.scope,active:r.active,permissions:sorted(r.permissions),version:r.version,revision:r.revision});
const levelPolicy=l=>({code:l.code,revision:l.revision,allowedScopes:l.allowedScopes,permissions:l.permissions.map(p=>({permission:p.permission,scope:p.scope,mandatory:p.mandatory})).sort((a,b)=>a.permission.localeCompare(b.permission))});
const roleIntent=r=>({code:r.code,name:r.name,description:r.description??null,scope:r.scope,active:r.active,permissions:sorted(r.permissions)});
const levelIntent=l=>({code:l.code,permissions:l.permissions.map(p=>({permission:p.permission,scope:p.scope,mandatory:p.mandatory})).sort((a,b)=>a.permission.localeCompare(b.permission))});

export class RolloutError extends Error {constructor(message,status){super(message);this.name='RolloutError';this.status=status;}}

function validateTemplate(){
 if(template.schemaVersion!==1||matrix.schemaVersion!==1)throw new RolloutError('Unsupported template schema');
 for(const role of template.roles){const s=matrix.sources.find(s=>s.kind==='ROLE'&&s.id===role.code);if(!s||s.scopeStatus!=='APPROVED'||s.defaultScope!==role.scope)throw new RolloutError('Role template is not approved');for(const code of role.permissions)if(!s.entries.some(e=>e.permission===code&&e.status==='APPROVED'&&e.scopes.includes(role.scope)))throw new RolloutError('Unapproved Role permission in template');}
 for(const level of template.levels){const s=matrix.sources.find(s=>s.kind==='MANAGEMENT_LEVEL'&&s.id===level.level);for(const grant of level.grants)if(!s?.entries.some(e=>e.permission===grant.permission&&e.status==='APPROVED'&&e.scopes.includes(grant.scope)&&!!e.mandatory===grant.mandatory))throw new RolloutError('Unapproved Level permission in template');}
}
validateTemplate();

/** API-only adapter: never connects to a database or changes Account/RoleGrant/catalog/status. */
export class AdminApi {
 constructor(base,token){const url=new URL(base);if(!['http:','https:'].includes(url.protocol)||url.username||url.password||url.search||url.hash||!['','/'].includes(url.pathname))throw new RolloutError('Use an API origin without credentials/path/query');this.base=url.origin;this.token=token;if(!token)throw new RolloutError('Missing bearer token environment variable');}
 async request(path,method='GET',body){let response;try{response=await fetch(this.base+path,{method,headers:{Authorization:`Bearer ${this.token}`,...(body?{'Content-Type':'application/json'}:{})},body:body?JSON.stringify(body):undefined,signal:AbortSignal.timeout(30000)});}catch{throw new RolloutError('API request failed; outcome may be unknown. Inspect the receipt and audit before retrying.');}if(!response.ok)throw new RolloutError(`API ${method} ${path} returned ${response.status}`,response.status);return response.status===204?null:response.json();}
 async snapshot(){const [workspace,levels,actor]=await Promise.all([this.request('/api/access/roles/workspace'),this.request('/api/access/levels'),this.request('/api/auth/me')]);return {mode:'LIVE_API',apiBase:this.base,actorId:actor.accountId,
   ...(lifecycle ? {actorType:actor.accountType,history:await lifecycleHistory(this)} : {}),
   writeAccess:{roleCreate:workspace.canCreate,roles:Object.fromEntries(workspace.roles.map(r=>[r.code,r.canConfigure])),permissions:sorted(workspace.permissions.filter(p=>p.editable).map(p=>p.code)),levels:Object.fromEntries(levels.levels.map(l=>[l.code,{canConfigure:l.canConfigure,permissions:sorted(l.editablePermissions)}]))},catalog:workspace.permissions.map(p=>({code:p.code,active:p.active})).sort((a,b)=>a.code.localeCompare(b.code)),roles:workspace.roles.map(rolePolicy).sort((a,b)=>a.code.localeCompare(b.code)),levels:levels.levels.map(levelPolicy).sort((a,b)=>a.code.localeCompare(b.code))};}
 async write(op,reason){if(op.kind==='ROLE'){const r=op.after;const body={...roleIntent(r),version:op.before?.version,reason};return this.request(op.before?`/api/access/roles/${op.before.id}/configuration`:'/api/access/roles',op.before?'PUT':'POST',op.before?{revision:op.before.revision,role:body}:body);}return this.request(`/api/access/levels/${op.code}/configuration`,'PUT',{revision:op.before.revision,changes:op.additions.map(g=>({permission:g.permission,scope:g.scope})),reason});}
 async restore(entry,reason){if(entry.kind==='ROLE'){const current=entry.current;const original=entry.before??{...current,permissions:[]};return this.request(`/api/access/roles/${current.id}/configuration`,'PUT',{revision:current.revision,role:{...roleIntent(original),version:current.version,reason}});}return this.request(`/api/access/levels/${entry.code}/configuration`,'PUT',{revision:entry.current.revision,changes:entry.additions.map(g=>({permission:g.permission,scope:null})),reason});}
}

export function developmentSnapshot(data){
 if(data.readOnly!=='on'||data.isolation!=='repeatable read')throw new RolloutError('Development evidence must be an explicit read-only snapshot');
 return {mode:'OFFLINE_REVIEW_ONLY',apiBase:null,actorId:null,catalog:data.catalog.map(p=>({code:p.code,active:p.active})).sort((a,b)=>a.code.localeCompare(b.code)),roles:data.roles.map(r=>rolePolicy({...r,scope:r.default_scope,revision:null})),levels:template.levels.map(t=>levelPolicy({code:t.level,revision:null,allowedScopes:matrix.sources.find(s=>s.id===t.level).allowedScopes,permissions:data.levelLinks.filter(l=>l.management_level===t.level).map(l=>({permission:l.code,scope:l.scope,mandatory:l.mandatory}))}))};
}

export function buildPlan(snapshot){
 if (lifecycle) {
  try { guardLifecycle(snapshot, previous); }
  catch (error) { throw new RolloutError(error.message); }
 }
 const operations=[],conflicts=[],notes=[];const catalog=new Map(snapshot.catalog.map(p=>[p.code,p]));
 for(const code of matrix.catalog.filter(code=>!catalog.has(code)))notes.push({code:'CATALOG_BASELINE_GAP',permission:code});
 const required=sorted([...template.roles.flatMap(r=>r.permissions),...template.levels.flatMap(l=>l.grants.map(g=>g.permission))]);
 for(const code of required)if(!catalog.get(code)?.active)conflicts.push({code:'REQUIRED_PERMISSION_MISSING_OR_INACTIVE',permission:code});
 for(const desired of template.levels){
  const before=snapshot.levels.find(l=>l.code===desired.level);if(!before){conflicts.push({code:'MISSING_FIXED_LEVEL',level:desired.level});continue;}
  const additions=[];
  for(const g of desired.grants){const existing=before.permissions.find(p=>p.permission===g.permission);
   if(g.mandatory&&(!existing||!existing.mandatory||existing.scope!=='SELF')){conflicts.push({code:'MANDATORY_BASELINE_DRIFT',level:desired.level,permission:g.permission});continue;}
   if(existing&&existing.scope!==g.scope){conflicts.push({code:'LEVEL_SCOPE_CONFLICT',level:desired.level,permission:g.permission,current:existing.scope,approved:g.scope});continue;}
   if(!existing&&!g.mandatory){if(!before.allowedScopes.includes(g.scope))conflicts.push({code:'SCOPE_CONTRACT_CONFLICT',level:desired.level,scope:g.scope});else additions.push(g);}
  }
  if(additions.length)operations.push({kind:'LEVEL',code:desired.level,before,after:{...before,permissions:[...before.permissions,...additions].map(g=>({permission:g.permission,scope:g.scope,mandatory:g.mandatory})).sort((a,b)=>a.permission.localeCompare(b.permission))},additions});
 }
 for(const desired of template.roles){
  const before=snapshot.roles.find(r=>r.code===desired.code);
  if(before&&!before.active){conflicts.push({code:'INACTIVE_ROLE_PRESERVED',role:desired.code});continue;}
  if(before&&before.scope!==desired.scope){conflicts.push({code:'ROLE_SCOPE_CONFLICT',role:desired.code,current:before.scope,approved:desired.scope,preservedExtraPermissions:before.permissions.filter(p=>!desired.permissions.includes(p))});continue;}
  const additions=desired.permissions.filter(p=>!before?.permissions.includes(p));
  if(!before||additions.length)operations.push({kind:'ROLE',code:desired.code,before:before??null,after:before?{...before,permissions:sorted([...before.permissions,...desired.permissions])}:{code:desired.code,name:desired.code,description:null,scope:desired.scope,active:true,permissions:sorted(desired.permissions)},additions});
 }
 if (lifecycle && snapshot.mode === 'LIVE_API') conflicts.push(...lifecycleConflicts(snapshot, operations, identities));
 const unsigned={schemaVersion:1,templateId:template.id,templateHash,mode:snapshot.mode,apiBase:snapshot.apiBase,snapshot,operations,conflicts,notes};return {...unsigned,planHash:hash(unsigned)};
}

function checkPlan(plan){if(plan.schemaVersion!==1||plan.templateHash!==templateHash||plan.templateId!==template.id)throw new RolloutError('Plan/template mismatch');const rebuilt=buildPlan(plan.snapshot);if(!equal(plan,rebuilt))throw new RolloutError('Plan differs from the approved template and pinned snapshot');if(plan.mode!=='LIVE_API')throw new RolloutError('Offline development diff is review-only and cannot be applied');if(plan.conflicts.length)throw new RolloutError('Plan has unresolved configuration conflicts');}
const find=(snapshot,op)=>op.kind==='ROLE'?snapshot.roles.find(r=>r.code===op.code):snapshot.levels.find(l=>l.code===op.code);
function satisfied(snapshot,op){const current=find(snapshot,op);if(!current)return false;if(op.kind==='ROLE'){const t=template.roles.find(r=>r.code===op.code);return current.active&&current.scope===t.scope&&t.permissions.every(p=>current.permissions.includes(p));}return op.additions.every(g=>current.permissions.some(p=>p.permission===g.permission&&p.scope===g.scope));}
function pinMatches(current,before,kind){if(!current||!before)return !current&&!before;return current.revision===before.revision&&(kind==='ROLE'?current.id===before.id&&current.version===before.version&&equal(roleIntent(current),roleIntent(before)):equal(levelIntent(current),levelIntent(before)));}
function auditReason(mode,batch,reason){if(typeof reason!=='string'||!reason.trim())throw new RolloutError('A nonblank reason is required');const value=`IAM-01 ${mode} ${batch}: ${reason.trim()}`;if(value.length>2000)throw new RolloutError('Reason including batch marker exceeds 2000 characters');return value;}
function requireWriteAccess(snapshot,operations){for(const op of operations){const a=snapshot.writeAccess;const allowed=op.kind==='ROLE'?a&&(op.before?a.roles[op.code]:a.roleCreate)&&op.additions.every(p=>a.permissions.includes(p)):a?.levels[op.code]?.canConfigure&&op.additions.every(g=>a.levels[op.code].permissions.includes(g.permission));if(!allowed)throw new RolloutError(`Backend write affordance denies ${op.kind} ${op.code}; no writes attempted`,403);}}

/** Preflight every object before the first write. Each API operation has its own existing DB transaction. */
export async function applyPlan(api,plan,reason,saveReceipt=()=>{}){
 checkPlan(plan);if(api.base!==plan.apiBase)throw new RolloutError('API origin does not match reviewed plan');
 const current=await api.snapshot();const fresh=buildPlan(current);if(fresh.conflicts.length)throw new RolloutError('Current configuration conflicts with approved defaults');
 if (lifecycle && (current.actorId !== plan.snapshot.actorId || (fresh.operations.length && !equal(current,plan.snapshot))))
  throw new RolloutError('Stale LIFE-06 snapshot or actor',409);
 const actions=[];for(const op of plan.operations){if(satisfied(current,op))continue;if(!pinMatches(find(current,op),op.before,op.kind))throw new RolloutError(`Stale revision for ${op.kind} ${op.code}`,409);actions.push(op);}
 // A reviewed empty plan cannot authorize later additions on objects not in that plan.
 if(fresh.operations.some(op=>!plan.operations.some(p=>p.kind===op.kind&&p.code===op.code)))throw new RolloutError('Current diff contains changes outside the reviewed plan',409);
 requireWriteAccess(current,actions);
 const batch=randomUUID();const audit=auditReason('apply',batch,reason);const receipt={schemaVersion:1,templateId:template.id,templateHash,apiBase:api.base,batch,planHash:plan.planHash,...(lifecycle ? {actorId:current.actorId} : {}),reason:audit,status:'IN_PROGRESS',entries:[],skipped:plan.operations.length-actions.length};saveReceipt(receipt);
 try{for(const op of actions){const entry={kind:op.kind,code:op.code,before:op.before,additions:op.additions,status:'PENDING'};receipt.entries.push(entry);saveReceipt(receipt);
   let response;try{response=await api.write(op,audit);}catch(error){entry.status=error.status&&error.status<500?'REJECTED':'OUTCOME_UNKNOWN';throw error;}
   if (lifecycle) entry.response = op.kind==='ROLE' ? {version:response?.version} : {revision:response?.revision};
   entry.status='COMMITTED_UNVERIFIED';saveReceipt(receipt);const after=await api.snapshot();entry.after=find(after,op);
   const intentMatches=entry.after&&equal(op.kind==='ROLE'?roleIntent(entry.after):levelIntent(entry.after),op.kind==='ROLE'?roleIntent(op.after):levelIntent(op.after));
   const responseMatches=entry.after&&(op.kind==='ROLE'?entry.after.version===response?.version:entry.after.revision===response?.revision);
   if(!satisfied(after,op)||!intentMatches||!responseMatches||(lifecycle&&!validLifecycleEntry(entry)))throw new RolloutError('Committed configuration could not be pinned to the API response; reconcile the receipt and audit');entry.status='COMMITTED';saveReceipt(receipt);
   if (lifecycle) {
    // The server pins each target. Detect intervening edits to other targets too.
    Object.assign(find(current,op),entry.after);
    if (op.kind==='ROLE') current.history.roles++;
    else current.history.levels+=op.additions.length;
    if (!equal(current,after)) throw new RolloutError('LIFE-06 configuration changed during apply',409);
   }
  }receipt.status='APPLIED';saveReceipt(receipt);return receipt;
 }catch(error){receipt.status='PARTIAL_OR_FAILED';receipt.error={message:error.message,status:error.status??null};saveReceipt(receipt);throw error;}
}

function checkReceipt(receipt){
 if(receipt.schemaVersion!==1||receipt.templateHash!==templateHash||receipt.templateId!==template.id||!Array.isArray(receipt.entries))throw new RolloutError('Receipt/template mismatch');
 const keys=new Set();for(const e of receipt.entries){const key=e.kind+':'+e.code;if(keys.has(key))throw new RolloutError('Duplicate receipt target');keys.add(key);
  const approved=e.kind==='ROLE'?template.roles.find(r=>r.code===e.code):e.kind==='LEVEL'?template.levels.find(l=>l.level===e.code):null;if(!approved)throw new RolloutError('Receipt target is outside approved defaults');
  if(e.status==='REJECTED')continue;if(e.status!=='COMMITTED')throw new RolloutError('Receipt has an uncertain outcome; reconcile API audit before rollback');
  if(lifecycle && (!validLifecycleEntry(e) || (e.kind==='ROLE' ? e.response?.version!==e.after.version : e.response?.revision!==e.after.revision)))
   throw new RolloutError('Invalid LIFE-06 receipt delta or revision');
  if(e.kind==='ROLE'){
   const allowed=new Set(approved.permissions);if(!Array.isArray(e.additions)||e.additions.some(p=>!allowed.has(p)))throw new RolloutError('Invalid rollback permission delta');
   if(e.before&&(!e.before.active||e.before.scope!==approved.scope||!equal(roleIntent(e.after),{...roleIntent(e.before),permissions:sorted([...e.before.permissions,...e.additions])})))throw new RolloutError('Receipt would restore unverified Role metadata');
   if(!e.before&&(!e.after.active||e.after.scope!==approved.scope||!equal(sorted(e.after.permissions),sorted(approved.permissions))))throw new RolloutError('Invalid created Role receipt');
  }else if(e.additions.some(g=>g.mandatory||!approved.grants.some(a=>!a.mandatory&&a.permission===g.permission&&a.scope===g.scope))||!equal(levelIntent(e.after),levelIntent({...e.before,permissions:[...e.before.permissions,...e.additions]})))throw new RolloutError('Invalid Level rollback delta');
 }
}
export async function rollbackPlan(api,receipt){
 checkReceipt(receipt);if(api.base!==receipt.apiBase)throw new RolloutError('API origin does not match receipt');const current=await api.snapshot(),operations=[],conflicts=[];
 if(lifecycle && (current.actorType!=='SYSTEM_OWNER'||!receipt.actorId||current.actorId!==receipt.actorId))
  throw new RolloutError('LIFE-06 rollback requires the original SYSTEM_OWNER',403);
 for(const entry of [...receipt.entries].reverse().filter(e=>e.status==='COMMITTED')){
  const actual=find(current,entry);const desired=entry.kind==='ROLE'?(entry.before?roleIntent(entry.before):{...roleIntent(entry.after),permissions:[]}):levelIntent(entry.before);
  if(actual&&equal(entry.kind==='ROLE'?roleIntent(actual):levelIntent(actual),desired))continue;
  if(!pinMatches(actual,entry.after,entry.kind)){conflicts.push({kind:entry.kind,code:entry.code,codeReason:'POST_APPLY_CONFIGURATION_CHANGED'});continue;}
  operations.push({...entry,current:actual,restored:desired,residualCreatedRole:entry.kind==='ROLE'&&!entry.before});
 }
 const unsigned={schemaVersion:1,templateHash,apiBase:api.base,batch:receipt.batch,receiptHash:hash(receipt),operations,conflicts};return {...unsigned,rollbackHash:hash(unsigned)};
}
export async function rollback(api,receipt,reviewed,reason,saveReceipt=()=>{}){
 const fresh=await rollbackPlan(api,receipt);if(!equal(fresh,reviewed))throw new RolloutError('Rollback plan is stale or changed',409);if(fresh.conflicts.length)throw new RolloutError('Rollback would overwrite post-rollout configuration',409);
 requireWriteAccess(await api.snapshot(),fresh.operations.map(op=>({kind:op.kind,code:op.code,before:op.current,additions:op.kind==='ROLE'?[]:op.additions})));
 const batch=randomUUID(),audit=auditReason('rollback',batch,reason);const result={schemaVersion:1,apiBase:api.base,batch,sourceBatch:receipt.batch,reason:audit,status:'IN_PROGRESS',entries:[]};saveReceipt(result);
 try{for(const op of fresh.operations){const entry={kind:op.kind,code:op.code,residualCreatedRole:op.residualCreatedRole,status:'PENDING'};result.entries.push(entry);saveReceipt(result);let response;try{response=await api.restore(op,audit);}catch(error){entry.status=error.status&&error.status<500?'REJECTED':'OUTCOME_UNKNOWN';throw error;}entry.status='COMMITTED_UNVERIFIED';saveReceipt(result);const after=find(await api.snapshot(),op);
   if (lifecycle) {entry.before=op.current;entry.after=after;entry.additions=op.additions;}
   const intent=after&&(op.kind==='ROLE'?roleIntent(after):levelIntent(after));if(!equal(intent,op.restored)||(op.kind==='ROLE'?after?.version!==response?.version:after?.revision!==response?.revision))throw new RolloutError('Rollback commit could not be pinned; reconcile receipt and audit');entry.status='COMMITTED';saveReceipt(result);}result.status='ROLLED_BACK';saveReceipt(result);return result;
 }catch(error){result.status='PARTIAL_OR_FAILED';result.error={message:error.message,status:error.status??null};saveReceipt(result);throw error;}
}

const load=path=>JSON.parse(readFileSync(resolve(path),'utf8').replace(/^\uFEFF/,''));
const save=(path,value)=>{const target=resolve(path),temporary=target+'.tmp';writeFileSync(temporary,JSON.stringify(value,null,2)+'\n',{mode:0o600});renameSync(temporary,target);};
async function cli(){
 const {values,positionals}=args;
 const command=positionals[0];if(!['dry-run','apply','rollback-dry-run','rollback'].includes(command)||positionals.length!==1||!values.out)throw new RolloutError('Usage: node tools/iam/rollout.mjs dry-run|apply|rollback-dry-run|rollback [--life06] --out PATH [--url ORIGIN --token-env ENV] [--plan PATH --receipt PATH --reason TEXT] [--development-snapshot PATH]');
 if(command==='dry-run'&&values['development-snapshot']){const plan=buildPlan(developmentSnapshot(load(values['development-snapshot'])));save(values.out,plan);console.log(JSON.stringify({mode:plan.mode,operations:plan.operations.length,conflicts:plan.conflicts.length,notes:plan.notes.length,planHash:plan.planHash}));return;}
 if(values['development-snapshot'])throw new RolloutError('Development snapshot supports dry-run only');const api=new AdminApi(values.url,process.env[values['token-env']]);
 if(command==='dry-run'){const plan=buildPlan(await api.snapshot());save(values.out,plan);console.log(JSON.stringify({operations:plan.operations.length,conflicts:plan.conflicts.length,notes:plan.notes.length,planHash:plan.planHash}));return;}
 if(command==='apply'){const result=await applyPlan(api,load(values.plan),values.reason,r=>save(values.out,r));console.log(JSON.stringify({status:result.status,committed:result.entries.filter(e=>e.status==='COMMITTED').length,skipped:result.skipped}));return;}
 const receipt=load(values.receipt);if(command==='rollback-dry-run'){const plan=await rollbackPlan(api,receipt);save(values.out,plan);console.log(JSON.stringify({operations:plan.operations.length,conflicts:plan.conflicts.length,residualCreatedRoles:plan.operations.filter(o=>o.residualCreatedRole).map(o=>o.code),rollbackHash:plan.rollbackHash}));return;}
 const result=await rollback(api,receipt,load(values.plan),values.reason,r=>save(values.out,r));console.log(JSON.stringify({status:result.status,committed:result.entries.filter(e=>e.status==='COMMITTED').length}));
}
if(isCli)cli().catch(e=>{console.error(e instanceof RolloutError?e.message:'Rollout failed; inspect the plan/receipt and server audit.');process.exitCode=1;});
