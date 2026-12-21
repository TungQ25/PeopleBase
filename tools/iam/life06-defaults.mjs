// LIFE-06 is an explicit, additive rollout for existing installations only.
// No role creation, account assignment or startup reconciliation.
export const lifecycleDelta = [
  ["CEO", "lifecycle.view", "ORGANIZATION"],
  ["CEO", "personnel_change.decide_major_ceo", "ORGANIZATION"],
  ["CEO", "resignation.decide_manager", "ORGANIZATION"],
  ["CEO", "temporary_inactive.decide_manager", "ORGANIZATION"],
  ["DEPARTMENT_MANAGER", "lifecycle.view", "DEPARTMENT"],
  ["DEPARTMENT_MANAGER", "resignation.cancel", "SELF"],
  ["DEPARTMENT_MANAGER", "resignation.create_self", "SELF"],
  ["DEPARTMENT_MANAGER", "resignation.decide_manager", "DEPARTMENT"],
  ["DEPARTMENT_MANAGER", "resignation.submit", "SELF"],
  ["DEPARTMENT_MANAGER", "resignation.update_draft", "SELF"],
  ["DEPARTMENT_MANAGER", "temporary_inactive.cancel", "SELF"],
  ["DEPARTMENT_MANAGER", "temporary_inactive.create_self", "SELF"],
  ["DEPARTMENT_MANAGER", "temporary_inactive.decide_manager", "DEPARTMENT"],
  ["DEPARTMENT_MANAGER", "temporary_inactive.submit", "SELF"],
  ["DEPARTMENT_MANAGER", "temporary_inactive.update_draft", "SELF"],
  ["EMPLOYEE", "resignation.cancel", "SELF"],
  ["EMPLOYEE", "resignation.create_self", "SELF"],
  ["EMPLOYEE", "resignation.submit", "SELF"],
  ["EMPLOYEE", "resignation.update_draft", "SELF"],
  ["EMPLOYEE", "temporary_inactive.cancel", "SELF"],
  ["EMPLOYEE", "temporary_inactive.create_self", "SELF"],
  ["EMPLOYEE", "temporary_inactive.submit", "SELF"],
  ["EMPLOYEE", "temporary_inactive.update_draft", "SELF"],
  ["TEAM_MANAGER", "lifecycle.view", "TEAM"],
  ["TEAM_MANAGER", "resignation.cancel", "SELF"],
  ["TEAM_MANAGER", "resignation.create_self", "SELF"],
  ["TEAM_MANAGER", "resignation.decide_manager", "TEAM"],
  ["TEAM_MANAGER", "resignation.submit", "SELF"],
  ["TEAM_MANAGER", "resignation.update_draft", "SELF"],
  ["TEAM_MANAGER", "temporary_inactive.cancel", "SELF"],
  ["TEAM_MANAGER", "temporary_inactive.create_self", "SELF"],
  ["TEAM_MANAGER", "temporary_inactive.decide_manager", "TEAM"],
  ["TEAM_MANAGER", "temporary_inactive.submit", "SELF"],
  ["TEAM_MANAGER", "temporary_inactive.update_draft", "SELF"],
  ["HR_MANAGER", "lifecycle.apply", "ORGANIZATION"],
  ["HR_MANAGER", "lifecycle.view", "ORGANIZATION"],
  ["HR_MANAGER", "personnel_change.decide_major_hr", "ORGANIZATION"],
  ["HR_MANAGER", "personnel_change.decide_minor", "ORGANIZATION"],
  ["HR_MANAGER", "resignation.decide_hr", "ORGANIZATION"],
  ["HR_MANAGER", "resignation.reroute", "ORGANIZATION"],
  ["HR_MANAGER", "temporary_inactive.decide_hr", "ORGANIZATION"],
  ["HR_MANAGER", "temporary_inactive.reroute", "ORGANIZATION"],
  ["HR_MANAGER", "temporary_inactive.return", "ORGANIZATION"],
  ["HR_SPECIALIST", "lifecycle.view", "ORGANIZATION"],
  ["HR_SPECIALIST", "personnel_change.cancel", "ORGANIZATION"],
  ["HR_SPECIALIST", "personnel_change.create", "ORGANIZATION"],
  ["HR_SPECIALIST", "personnel_change.decide_minor", "ORGANIZATION"],
  ["HR_SPECIALIST", "personnel_change.submit", "ORGANIZATION"],
  ["HR_SPECIALIST", "personnel_change.update_draft", "ORGANIZATION"],
  ["HR_SPECIALIST", "resignation.decide_hr", "ORGANIZATION"],
  ["HR_SPECIALIST", "temporary_inactive.decide_hr", "ORGANIZATION"],
];

export function includeLifecycle(template, matrix) {
  for (const [source, permission, scope] of lifecycleDelta) {
    const row = matrix.sources.find(item => item.id === source);
    const level = template.levels.find(item => item.level === source);
    const role = template.roles.find(item => item.code === source);
    if (!row || (!level && !role) || (role && role.scope !== scope) ||
        (level && !row.allowedScopes.includes(scope))) {
      throw new Error('Invalid LIFE-06 source or scope');
    }
    const rule = {permission, status: 'APPROVED', scopes: [scope], basis: 'OWNER_LIFE06'};
    if (level) {
      rule.mandatory = false;
      level.grants.push({permission, scope, mandatory: false, basis: rule.basis});
    } else {
      role.permissions.push(permission);
    }
    row.entries = [...row.entries.filter(e => e.permission !== permission), rule];
  }
  template.id = 'LIFE-06/approved-defaults-v4';
  template.catalogBaseline = 'V59';
}

// A missing older binding may be a deliberate revocation. Never repair it
// as part of this rollout, or silently recreate an absent role.
export function guardLifecycle(snapshot, previous) {
  for (const item of previous.levels) {
    const level = snapshot.levels.find(l => l.code === item.level);
    if (!level || item.grants.some(g => !level.permissions.some(p =>
      p.permission === g.permission && p.scope === g.scope && p.mandatory === g.mandatory))) {
      throw new Error('Review existing level policy before LIFE-06: ' + item.level);
    }
  }
  for (const item of previous.roles) {
    const role = snapshot.roles.find(r => r.code === item.code);
    if (!role?.active || role.scope !== item.scope ||
        item.permissions.some(p => !role.permissions.includes(p))) {
      throw new Error('Review existing role policy before LIFE-06: ' + item.code);
    }
  }
}

// Only the pristine V59 installation was approved. Audit totals avoid copying
// actor names and free-text audit reasons into the snapshot.
export async function lifecycleHistory(api) {
  const [roles, levels] = await Promise.all([
    api.request('/api/access/roles/audit?size=1'),
    api.request('/api/access/levels/audit?size=1')
  ]);
  return {roles: roles.total, levels: levels.total};
}

export function lifecycleConflicts(snapshot, operations, identities) {
  const conflicts = [];
  const count = operations.reduce((n, op) => n + op.additions.length, 0);
  const {roles, levels, history} = snapshot;
  if (snapshot.actorType !== 'SYSTEM_OWNER' || !snapshot.actorId)
    conflicts.push({code: 'SYSTEM_OWNER_REQUIRED'});
  if (snapshot.catalog.filter(p => p.active).length !== 214 ||
      levels.length !== 4 || roles.length !== identities.length ||
      identities.some(t => !roles.some(r => r.code === t.code && r.name === t.name &&
        r.active === t.active && r.scope === t.scope && (r.active || !r.permissions.length))) ||
      [...roles, ...levels].some(r => !r.revision))
    conflicts.push({code: 'LIFE06_BASELINE_DRIFT'});
  if (count && (history?.roles !== 0 || history?.levels !== 0 || roles.some(r => r.version !== 0)))
    conflicts.push({code: 'REVIEW_CONFIGURATION_HISTORY'});
  // A partial deployment or any later revocation requires separate review.
  const bindings = [...roles, ...levels].reduce((n, row) => n + row.permissions.length, 0);
  if ((count && count !== 51) || bindings + count !== 92)
    conflicts.push({code: 'UNEXPECTED_LIFE06_DELTA'});
  return conflicts;
}

export function validLifecycleEntry(entry) {
  const {before, after, code, kind, additions} = entry;
  if (before?.code !== code || after?.code !== code || !before.revision ||
      !after.revision || before.revision === after.revision) return false;
  const expected = lifecycleDelta.filter(([source]) => source === code);
  if (!expected.length || additions.length !== expected.length) return false;
  if (kind === 'ROLE' && (before.id !== after.id || after.version !== before.version + 1))
    return false;
  return expected.every(([, permission, scope]) => kind === 'ROLE'
    ? before.scope === scope && !before.permissions.includes(permission) && additions.includes(permission)
    : !before.permissions.some(p => p.permission === permission) &&
      additions.some(g => g.permission === permission && g.scope === scope && g.mandatory === false));
}
