-- BASE-01 Owner-approved one-time initialization of PeopleBase Hybrid RBAC V1.1.
-- Grants: IAM-02/approved-defaults-v2 (39 links). Role identities: BASE-01 section 5.2.
-- Flyway history is the initialization provenance; this is not a user command/audit event.
-- Existing policy is preserved, never reconciled automatically. Ambiguous state fails closed.
SET LOCAL lock_timeout = '5s';
LOCK TABLE permissions, roles, role_permissions, management_level_permissions,
    account_roles, audit_logs IN SHARE ROW EXCLUSIVE MODE;

DO $$
DECLARE
    policy CONSTANT JSONB := '{
      "levels": [
        {"level":"EMPLOYEE","permission":"employee.view_self","scope":"SELF","mandatory":true},
        {"level":"EMPLOYEE","permission":"employee.update_self","scope":"SELF","mandatory":true},
        {"level":"TEAM_MANAGER","permission":"employee.view_self","scope":"SELF","mandatory":true},
        {"level":"TEAM_MANAGER","permission":"employee.update_self","scope":"SELF","mandatory":true},
        {"level":"TEAM_MANAGER","permission":"employee.view","scope":"TEAM","mandatory":false},
        {"level":"DEPARTMENT_MANAGER","permission":"employee.view_self","scope":"SELF","mandatory":true},
        {"level":"DEPARTMENT_MANAGER","permission":"employee.update_self","scope":"SELF","mandatory":true},
        {"level":"DEPARTMENT_MANAGER","permission":"employee.view","scope":"DEPARTMENT","mandatory":false},
        {"level":"CEO","permission":"employee.view_self","scope":"SELF","mandatory":true},
        {"level":"CEO","permission":"employee.update_self","scope":"SELF","mandatory":true},
        {"level":"CEO","permission":"employee.view","scope":"ORGANIZATION","mandatory":false},
        {"level":"CEO","permission":"organization.view","scope":"ORGANIZATION","mandatory":false}
      ],
      "roles": [
        {"code":"HR_SPECIALIST","name":"HR Specialist","active":true,"permissions":[
          "account.view","account.provision","account.resend_activation","employee.view",
          "employee.create","employee.update","employee.confirm_join","employee.cancel_onboarding","organization.view"]},
        {"code":"HR_MANAGER","name":"HR Manager","active":true,"permissions":[
          "account.view","account.provision","account.resend_activation","account.lock","account.unlock",
          "account.disable","account.revoke_sessions","role.view","employee.view","employee.create",
          "employee.update","employee.confirm_join","employee.cancel_onboarding","organization.view",
          "department.create","department.update","position.create","position.update"]},
        {"code":"CB_SPECIALIST","name":"C&B Specialist","active":false,"permissions":[]},
        {"code":"FINANCE","name":"Finance","active":false,"permissions":[]}
      ]
    }';
    unseeded BOOLEAN;
    item JSONB;
    existing_role roles%ROWTYPE;
    initialized_role_id BIGINT;
    sequence_used BOOLEAN;
    sequence_value BIGINT;
BEGIN
    -- Resolve all natural keys and validate ALL prerequisites before the first policy write.
    IF EXISTS (
        SELECT 1 FROM (
            SELECT x->>'permission' AS code FROM jsonb_array_elements(policy->'levels') x
            UNION
            SELECT jsonb_array_elements_text(x->'permissions') FROM jsonb_array_elements(policy->'roles') x
        ) required
        LEFT JOIN permissions p ON p.code = required.code
        WHERE p.id IS NULL OR NOT p.active
    ) THEN
        RAISE EXCEPTION 'BASE-01: required Permission missing or inactive; use IAM reconciliation';
    END IF;

    -- Four fixed Management Levels are enum values, not independently seeded table identities.
    IF EXISTS (SELECT 1 FROM management_level_permissions
               WHERE management_level NOT IN ('EMPLOYEE','TEAM_MANAGER','DEPARTMENT_MANAGER','CEO')) THEN
        RAISE EXCEPTION 'BASE-01: unknown Management Level; use IAM reconciliation';
    END IF;

    unseeded := NOT EXISTS (SELECT 1 FROM roles WHERE code IN ('HR_SPECIALIST','HR_MANAGER'));
    IF unseeded THEN
        -- Absence alone is not initialization evidence. Require the untouched V3 policy,
        -- unused Role identities, no grants, and no policy administration history.
        EXECUTE format('SELECT is_called FROM %s', pg_get_serial_sequence('roles','id')) INTO sequence_used;
        IF sequence_used OR EXISTS (SELECT 1 FROM roles) OR EXISTS (SELECT 1 FROM account_roles)
           OR EXISTS (SELECT 1 FROM audit_logs WHERE entity_type IN ('Role','ManagementLevel')
                      OR action IN ('ROLE_CREATED','ROLE_CONFIGURED','LEVEL_PERMISSION_CONFIGURED','ROLE_GRANTED','ROLE_REVOKED')) THEN
            RAISE EXCEPTION 'BASE-01: absent defaults have existing policy provenance; use IAM reconciliation';
        END IF;
        EXECUTE format('SELECT is_called FROM %s', pg_get_serial_sequence('role_permissions','id')) INTO sequence_used;
        IF sequence_used THEN
            RAISE EXCEPTION 'BASE-01: prior Role Permission history is ambiguous; use IAM reconciliation';
        END IF;
        EXECUTE format('SELECT last_value FROM %s', pg_get_serial_sequence('management_level_permissions','id')) INTO sequence_value;
        IF sequence_value > COALESCE((SELECT max(id) FROM management_level_permissions),0)
           OR (SELECT count(*) FROM management_level_permissions) <> 10
           OR EXISTS (SELECT 1 FROM management_level_permissions
                      WHERE version <> 0 OR created_by IS NOT NULL OR updated_by IS NOT NULL OR updated_at <> created_at) THEN
            RAISE EXCEPTION 'BASE-01: Management Level policy is not an untouched V3 baseline; use IAM reconciliation';
        END IF;
    END IF;

    FOR item IN SELECT value FROM jsonb_array_elements(policy->'levels') LOOP
        IF unseeded AND item->>'level' = 'CEO' AND item->>'scope' = 'ORGANIZATION' THEN
            IF EXISTS (SELECT 1 FROM management_level_permissions m JOIN permissions p ON p.id=m.permission_id
                       WHERE m.management_level='CEO' AND p.code=item->>'permission') THEN
                RAISE EXCEPTION 'BASE-01: partial CEO policy; use IAM reconciliation';
            END IF;
        ELSIF NOT EXISTS (
            SELECT 1 FROM management_level_permissions m JOIN permissions p ON p.id=m.permission_id
            WHERE m.management_level=item->>'level' AND p.code=item->>'permission'
              AND m.scope=item->>'scope' AND m.mandatory=(item->>'mandatory')::BOOLEAN
        ) THEN
            RAISE EXCEPTION 'BASE-01: missing or conflicting approved Level permission; use IAM reconciliation';
        END IF;
    END LOOP;

    FOR item IN SELECT value FROM jsonb_array_elements(policy->'roles') LOOP
        SELECT * INTO existing_role FROM roles WHERE code=item->>'code';
        IF FOUND THEN
            IF existing_role.default_scope <> 'ORGANIZATION' OR existing_role.active <> (item->>'active')::BOOLEAN THEN
                RAISE EXCEPTION 'BASE-01: existing Role scope/status conflicts with initialization policy; use IAM reconciliation';
            END IF;
            IF (item->>'active')::BOOLEAN THEN
                IF EXISTS (SELECT 1 FROM jsonb_array_elements_text(item->'permissions') required(code)
                           WHERE NOT EXISTS (SELECT 1 FROM role_permissions rp JOIN permissions p ON p.id=rp.permission_id
                                             WHERE rp.role_id=existing_role.id AND p.code=required.code)) THEN
                    RAISE EXCEPTION 'BASE-01: partial HR policy may reflect a revocation; use IAM reconciliation';
                END IF;
            ELSIF EXISTS (SELECT 1 FROM role_permissions WHERE role_id=existing_role.id)
               OR EXISTS (SELECT 1 FROM account_roles WHERE role_id=existing_role.id) THEN
                RAISE EXCEPTION 'BASE-01: future-module Role already has permissions/grants; use IAM reconciliation';
            END IF;
        ELSIF NOT unseeded AND (item->>'active')::BOOLEAN THEN
            RAISE EXCEPTION 'BASE-01: partially initialized HR Role identities; use IAM reconciliation';
        ELSE
            -- Missing placeholder identity is safe only if available history has no prior identity.
            IF EXISTS (SELECT 1 FROM audit_logs a WHERE
                       (a.entity_type='Role' AND
                        (COALESCE(a.before_data->'values',a.before_data)->>'code'=item->>'code'
                         OR COALESCE(a.after_data->'values',a.after_data)->>'code'=item->>'code'
                         OR a.entity_id IS NULL OR NOT EXISTS (SELECT 1 FROM roles r WHERE r.id=a.entity_id)))
                       OR (a.action IN ('ROLE_GRANTED','ROLE_REVOKED') AND
                           (COALESCE(a.before_data->'values',a.before_data)->>'role'=item->>'code'
                            OR COALESCE(a.after_data->'values',a.after_data)->>'role'=item->>'code'))) THEN
                RAISE EXCEPTION 'BASE-01: missing Role has prior or ambiguous history; use IAM reconciliation';
            END IF;
        END IF;
    END LOOP;

    -- Only the proven unseeded baseline receives grants. Complete existing policy stays untouched,
    -- including names/descriptions, versions, timestamps, additional rights and custom Roles.
    IF unseeded THEN
        INSERT INTO management_level_permissions(management_level,permission_id,scope,mandatory,created_by)
        SELECT 'CEO', p.id, 'ORGANIZATION', FALSE, 'FLYWAY_BASE_01'
        FROM permissions p WHERE p.code IN ('employee.view','organization.view');
    END IF;

    FOR item IN SELECT value FROM jsonb_array_elements(policy->'roles') LOOP
        IF NOT EXISTS (SELECT 1 FROM roles WHERE code=item->>'code') THEN
            INSERT INTO roles(code,name,default_scope,active,created_by)
            VALUES (item->>'code',item->>'name','ORGANIZATION',(item->>'active')::BOOLEAN,'FLYWAY_BASE_01')
            RETURNING id INTO initialized_role_id;
            INSERT INTO role_permissions(role_id,permission_id,created_by)
            SELECT initialized_role_id,p.id,'FLYWAY_BASE_01'
            FROM permissions p WHERE p.code IN (SELECT jsonb_array_elements_text(item->'permissions'));
        END IF;
    END LOOP;
END $$;
