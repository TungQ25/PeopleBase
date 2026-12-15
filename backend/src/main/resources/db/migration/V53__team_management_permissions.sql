-- ORG-02 Owner decisions: data-only catalog + unused fresh-policy initialization.
-- No update to applied baseline, existing Permission codes, or runtime Role policy.
DO $$
DECLARE
    existing_team_catalog BOOLEAN;
    pristine BOOLEAN;
    manager_id BIGINT;
    last_role_permission BIGINT;
    role_permission_seq TEXT;
    expected TEXT[] := ARRAY['account.disable','account.lock','account.provision','account.resend_activation',
      'account.revoke_sessions','account.unlock','account.view','department.create','department.update',
      'employee.cancel_onboarding','employee.confirm_join','employee.create','employee.update','employee.view',
      'organization.view','position.create','position.update','role.view'];
BEGIN
    LOCK TABLE permissions, roles, role_permissions, management_level_permissions, user_accounts, account_roles, audit_logs IN SHARE ROW EXCLUSIVE MODE;
    SELECT EXISTS(SELECT 1 FROM permissions WHERE code IN ('team.create','team.update')) INTO existing_team_catalog;
    INSERT INTO permissions(code,name,module,active,created_by)
    VALUES ('team.create','Create Team','ORGANIZATION',TRUE,'FLYWAY_ORG_02'),
           ('team.update','Update Team','ORGANIZATION',TRUE,'FLYWAY_ORG_02')
    ON CONFLICT(code) DO NOTHING;

    SELECT id INTO manager_id FROM roles WHERE code='HR_MANAGER';
    role_permission_seq := pg_get_serial_sequence('role_permissions','id');
    EXECUTE format('SELECT last_value FROM %s',role_permission_seq) INTO last_role_permission;
    pristine := NOT existing_team_catalog
      AND NOT EXISTS(SELECT 1 FROM user_accounts)
      AND NOT EXISTS(SELECT 1 FROM account_roles)
      AND NOT EXISTS(SELECT 1 FROM audit_logs)
      AND (SELECT count(*) FROM roles)=4
      AND NOT EXISTS(SELECT 1 FROM roles WHERE created_by IS DISTINCT FROM 'FLYWAY_BASE_01'
        OR version<>0 OR updated_by IS NOT NULL OR updated_at<>created_at OR description IS NOT NULL)
      AND EXISTS(SELECT 1 FROM roles WHERE code='HR_MANAGER' AND name='HR Manager' AND active AND default_scope='ORGANIZATION')
      AND EXISTS(SELECT 1 FROM roles WHERE code='HR_SPECIALIST' AND name='HR Specialist' AND active AND default_scope='ORGANIZATION')
      AND EXISTS(SELECT 1 FROM roles WHERE code='CB_SPECIALIST' AND name='C&B Specialist' AND NOT active AND default_scope='ORGANIZATION')
      AND EXISTS(SELECT 1 FROM roles WHERE code='FINANCE' AND name='Finance' AND NOT active AND default_scope='ORGANIZATION')
      AND (SELECT count(*) FROM role_permissions)=27 AND last_role_permission=27
      AND NOT EXISTS(SELECT 1 FROM role_permissions WHERE created_by IS DISTINCT FROM 'FLYWAY_BASE_01'
        OR version<>0 OR updated_by IS NOT NULL OR updated_at<>created_at)
      AND (SELECT count(*) FROM role_permissions WHERE role_id=manager_id)=18
      AND NOT EXISTS(SELECT 1 FROM role_permissions rp JOIN permissions p ON p.id=rp.permission_id
        WHERE rp.role_id=manager_id AND (NOT(p.code=ANY(expected)) OR NOT p.active))
      AND (SELECT count(*) FROM role_permissions rp JOIN roles r ON r.id=rp.role_id WHERE r.code='HR_SPECIALIST')=9
      AND NOT EXISTS(SELECT 1 FROM role_permissions rp JOIN roles r ON r.id=rp.role_id JOIN permissions p ON p.id=rp.permission_id
        WHERE r.code='HR_SPECIALIST' AND (NOT p.active OR p.code NOT IN ('account.view','account.provision','account.resend_activation',
          'employee.view','employee.create','employee.update','employee.confirm_join','employee.cancel_onboarding','organization.view')))
      AND NOT EXISTS(SELECT 1 FROM role_permissions rp JOIN roles r ON r.id=rp.role_id WHERE r.code NOT IN ('HR_MANAGER','HR_SPECIALIST'))
      AND (SELECT count(*) FROM management_level_permissions)=12
      AND NOT EXISTS(SELECT 1 FROM management_level_permissions m JOIN permissions p ON p.id=m.permission_id WHERE NOT p.active OR NOT (
        (p.code IN ('employee.view_self','employee.update_self') AND m.scope='SELF' AND m.mandatory)
        OR (m.management_level='TEAM_MANAGER' AND p.code='employee.view' AND m.scope='TEAM' AND NOT m.mandatory)
        OR (m.management_level='DEPARTMENT_MANAGER' AND p.code='employee.view' AND m.scope='DEPARTMENT' AND NOT m.mandatory)
        OR (m.management_level='CEO' AND p.code IN ('employee.view','organization.view') AND m.scope='ORGANIZATION' AND NOT m.mandatory)));
    IF pristine THEN
        INSERT INTO role_permissions(role_id,permission_id,created_by)
        SELECT manager_id,id,'FLYWAY_ORG_02' FROM permissions WHERE code IN ('team.create','team.update');
    END IF;
    -- Accounts, custom metadata/links, previous code use, or ambiguous history preserve all
    -- Role/Level configuration. Existing runtime needs reviewed IAM reconciliation.
END $$;
