import { test } from 'node:test';
import assert from 'node:assert/strict';
import { buildPlan, template } from './rollout.mjs';
import { guardLifecycle, lifecycleDelta } from './life06-defaults.mjs';
import { readFileSync } from 'node:fs';

const before = JSON.parse(readFileSync(new URL('./approved-template.v1.json', import.meta.url)));
const matrix = JSON.parse(readFileSync(new URL('./default-permission-matrix.v1.json', import.meta.url)));
const copy = structuredClone;
const catalog = [...new Set([...matrix.catalog, ...lifecycleDelta.map(r => r[1])])];
function existing() {
  return {
    mode:'OFFLINE_REVIEW_ONLY', catalog:catalog.map(code => ({code, active:true})),
    levels:before.levels.map(l => ({code:l.level,
      allowedScopes:matrix.sources.find(s => s.id === l.level).allowedScopes,
      permissions:copy(l.grants)})),
    roles:before.roles.map(r => ({...copy(r),active:true}))
  };
}

test('LIFE-06 is opt-in and adds exactly 34 level and 17 role grants', async () => {
  const start = existing();
  assert.equal(template.id, before.id);
  assert.deepEqual(buildPlan(start).operations, []);
  const next = await import('./rollout.mjs?life06');
  const snapshot = copy(start);
  const plan = next.buildPlan(snapshot);
  assert.deepEqual(snapshot, start);
  assert.deepEqual(plan.conflicts, []);
  assert.equal(plan.operations.length, 6);
  assert.deepEqual(Object.fromEntries(plan.operations.map(op => [op.code, op.additions.length])),
    {EMPLOYEE:8, TEAM_MANAGER:11, DEPARTMENT_MANAGER:11, CEO:4, HR_SPECIALIST:8, HR_MANAGER:9});
  for (const op of plan.operations) {
    const collection = op.kind === 'ROLE' ? snapshot.roles : snapshot.levels;
    const i = collection.findIndex(row => row.code === op.code);
    assert.ok(i >= 0);
    collection[i] = op.after;
    for (const g of op.additions) {
      const p = g.permission ?? g;
      assert.match(p, /^(lifecycle|personnel_change|resignation|temporary_inactive)\./);
      assert.doesNotMatch(p, /protected|create_for_others|reconcile/);
      if (p === 'temporary_inactive.cancel') assert.equal(g.scope, 'SELF');
      if (p === 'personnel_change.cancel') assert.equal(op.code, 'HR_SPECIALIST');
    }
  }
  for (const group of [snapshot.levels,snapshot.roles]) {
    assert.equal(group.reduce((n, r) => n + r.permissions.length, 0), 46);
  }
  assert.deepEqual(next.buildPlan(snapshot).operations, []);
  assert.deepEqual(buildPlan(start).operations, []);
});

test('no automatic recovery of older grants, role creation or scope promotion', async () => {
  const next = await import('./rollout.mjs?life06');
  for (const change of [
    s => s.roles.pop(), s => s.roles[0].active=false,
    s => s.roles[0].permissions.pop(), s => s.levels[0].permissions.pop(),
    s => s.roles[0].scope='DEPARTMENT'
  ]) {
    const s=existing();
    change(s);
    assert.throws(() => guardLifecycle(s,before));
    assert.throws(() => next.buildPlan(s));
  }
  const custom=existing();
  custom.roles[0].permissions.push('contract.view');
  const op=next.buildPlan(custom).operations.find(o => o.code===custom.roles[0].code);
  assert.ok(op.after.permissions.includes('contract.view'));
  const missing=existing();
  missing.catalog.find(p => p.code==='resignation.submit').active=false;
  assert.ok(next.buildPlan(missing).conflicts.length);
  const conflict=existing();
  conflict.levels.find(l => l.code==='TEAM_MANAGER').permissions.push(
    {permission:'lifecycle.view',scope:'SELF',mandatory:false});
  assert.ok(next.buildPlan(conflict).conflicts.some(c => c.code==='LEVEL_SCOPE_CONFLICT'));
});

const life = await import('./rollout.mjs?life06');
const identities = JSON.parse(readFileSync(new URL('./default-role-initialization.v1.json', import.meta.url))).roles;

test('the complete source, permission and scope set matches the approved LIFE-06 matrix', () => {
  const expected = [];
  const add = (source, scope, ...permissions) => {
    for (const permission of permissions) expected.push([source, permission, scope]);
  };
  const org = 'ORGANIZATION';
  for (const type of ['temporary_inactive', 'resignation']) {
    for (const level of ['EMPLOYEE', 'TEAM_MANAGER', 'DEPARTMENT_MANAGER'])
      for (const action of ['create_self', 'update_draft', 'submit', 'cancel'])
        add(level, 'SELF', type + '.' + action);
    for (const [source, scope] of [['TEAM_MANAGER','TEAM'], ['DEPARTMENT_MANAGER','DEPARTMENT'], ['CEO',org]])
      add(source, scope, type + '.decide_manager');
    add('HR_SPECIALIST', org, type + '.decide_hr');
    add('HR_MANAGER', org, type + '.decide_hr', type + '.reroute');
  }
  add('TEAM_MANAGER', 'TEAM', 'lifecycle.view');
  add('DEPARTMENT_MANAGER', 'DEPARTMENT', 'lifecycle.view');
  add('CEO', org, 'lifecycle.view', 'personnel_change.decide_major_ceo');
  add('HR_SPECIALIST', org, 'lifecycle.view', 'personnel_change.create', 'personnel_change.update_draft',
    'personnel_change.submit', 'personnel_change.cancel', 'personnel_change.decide_minor');
  add('HR_MANAGER', org, 'lifecycle.view', 'lifecycle.apply', 'personnel_change.decide_minor',
    'personnel_change.decide_major_hr', 'temporary_inactive.return');
  const actual = life.buildPlan(existing()).operations.flatMap(op =>
    op.additions.map(g => [op.code, g.permission ?? g, g.scope ?? op.after.scope]));
  assert.deepEqual(actual.sort(), expected.sort());
});

function fixture() {
  const state = existing();
  const base = 'http://fixture.test';
  const writes = [];
  Object.assign(state, {mode:'LIVE_API', apiBase:base, actorId:1, actorType:'SYSTEM_OWNER',
    history:{roles:0, levels:0}, writeAccess:{roles:{HR_MANAGER:true, HR_SPECIALIST:true},
      permissions:catalog, levels:{}}});
  while (state.catalog.length < 214) state.catalog.push({code:'other.' + state.catalog.length, active:true});
  state.roles = identities.map((r, i) => ({...r, id:i+1, version:0, revision:'role-0', description:null,
    permissions:copy(before.roles.find(t => t.code === r.code)?.permissions ?? [])}));
  for (const l of state.levels) {
    l.revision = 'level-0';
    state.writeAccess.levels[l.code] = {canConfigure:true, permissions:catalog};
  }
  function set(op, next, reason) {
    const role = op.kind === 'ROLE';
    const row = (role ? state.roles : state.levels).find(r => r.code === op.code);
    assert.equal(row.revision, (op.current ?? op.before).revision);
    writes.push({code:op.code, reason});
    row.permissions = copy(next.permissions);
    row.revision += 'x';
    if (role) {
      row.version++;
      state.history.roles++;
    } else state.history.levels += op.additions.length;
    return copy(row);
  }
  return {state, writes, base, snapshot:async () => copy(state),
    write:async (op, reason) => set(op, op.after, reason),
    restore:async (op, reason) => set(op, op.before, reason)};
}

test('LIFE-06 rejects stale revisions, changed actor, changed access and unrelated Owner edits before writing', async () => {
  for (const change of [
    s => s.levels[3].revision += 'x', s => s.roles[0].revision += 'x',
    s => s.actorId++, s => s.actorType='MEMBER', s => s.roles[2].description='Owner',
    s => s.writeAccess.roles.HR_MANAGER=false, s => s.levels[1].allowedScopes=['SELF']
  ]) {
    const api = fixture();
    const plan = life.buildPlan(await api.snapshot());
    change(api.state);
    await assert.rejects(life.applyPlan(api, plan, 'test'));
    assert.deepEqual(api.writes, []);
  }
});

test('LIFE-06 refuses revoked grants, unknown history, altered roles, partial or extra live bindings', async () => {
  for (const change of [
    s => s.history.roles=2, s => s.history.levels=2, s => delete s.history,
    s => s.roles[0].version++, s => s.roles[0].name='Changed',
    s => s.roles[0].permissions.push('lifecycle.view'), s => s.roles[0].permissions.push('contract.view')
  ]) {
    const api = fixture();
    change(api.state);
    const plan = life.buildPlan(await api.snapshot());
    assert.ok(plan.conflicts.length);
    await assert.rejects(life.applyPlan(api, plan, 'test'));
    assert.deepEqual(api.writes, []);
  }
});

test('LIFE-06 pins every response, replays without writes and restores only its 51 grants', async () => {
  const api = fixture();
  const plan = life.buildPlan(await api.snapshot());
  const receipt = await life.applyPlan(api, plan, 'test');
  assert.equal(receipt.entries.length, 6);
  for (const [i, e] of receipt.entries.entries()) {
    assert.equal(e.status, 'COMMITTED');
    assert.equal(api.writes[i].reason, receipt.reason);
    assert.deepEqual(e.before, plan.operations[i].before);
    assert.deepEqual(e.additions, plan.operations[i].additions);
    assert.notEqual(e.before.revision, e.after.revision);
    assert.deepEqual(e.response, e.kind === 'ROLE' ? {version:e.after.version} : {revision:e.after.revision});
  }
  assert.equal((await life.applyPlan(api, plan, 'replay')).skipped, 6);
  assert.equal(api.writes.length, 6);
  const bad = copy(receipt);
  bad.entries.at(-1).before = null;
  await assert.rejects(life.rollbackPlan(api, bad));
  const review = await life.rollbackPlan(api, receipt);
  const result = await life.rollback(api, receipt, review, 'restore');
  assert.equal(result.entries.length, 6);
  assert.ok(result.entries.every(e => e.status === 'COMMITTED' && e.after.revision !== e.before.revision));
  assert.deepEqual(buildPlan(api.state).operations, []);
  assert.equal(life.buildPlan(api.state).operations.length, 6);
  await assert.rejects(life.applyPlan(api, plan, 'do not regrant'));
  assert.equal(api.writes.length, 12);
});

test('partial failure persists the committed prefix and rejected request, refuses unknown outcomes', async () => {
  for (const status of [409, 500]) {
    const api = fixture();
    const write = api.write;
    api.write = async (...args) => {
      if (api.writes.length === 2) throw new life.RolloutError('failure', status);
      return write(...args);
    };
    const saved = [];
    const plan = life.buildPlan(await api.snapshot());
    await assert.rejects(life.applyPlan(api, plan, 'test', r => saved.push(copy(r))));
    const receipt = saved.at(-1);
    assert.equal(receipt.status, 'PARTIAL_OR_FAILED');
    assert.deepEqual(receipt.entries.map(e => e.status), ['COMMITTED','COMMITTED',status===409?'REJECTED':'OUTCOME_UNKNOWN']);
    assert.equal(saved.at(-2).entries[2].status, 'PENDING');
    if (status === 500) await assert.rejects(life.rollbackPlan(api, receipt));
    else {
      const review = await life.rollbackPlan(api, receipt);
      assert.deepEqual(review.operations.map(op => op.code), ['TEAM_MANAGER','EMPLOYEE']);
      await life.rollback(api, receipt, review, 'restore');
      assert.equal(api.writes.length, 4);
    }
  }
});

test('Owner revision changed after rollback review blocks restoration even with identical permissions', async () => {
  const api = fixture();
  const receipt = await life.applyPlan(api, life.buildPlan(await api.snapshot()), 'test');
  const review = await life.rollbackPlan(api, receipt);
  api.state.roles[1].revision += 'x';
  await assert.rejects(life.rollback(api, receipt, review, 'stale'));
  const next = await life.rollbackPlan(api, receipt);
  assert.equal(next.conflicts[0].code, 'HR_MANAGER');
  await assert.rejects(life.rollback(api, receipt, next, 'blocked'));
  assert.equal(api.writes.length, 6);
});
