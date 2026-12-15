-- Catalog only. Organization Settings is a singleton with an additional SYSTEM_OWNER gate.
-- Fail on a conflicting catalog entry rather than adopting an unknown permission or grants.
INSERT INTO permissions(code, name, module, active, created_by)
VALUES ('organization_settings.view', 'View Organization Settings', 'ORGANIZATION', TRUE, 'FLYWAY_ORG_03'),
       ('organization_settings.configure', 'Configure Organization Settings', 'ORGANIZATION', TRUE, 'FLYWAY_ORG_03'),
       ('organization_settings.approve', 'Approve Organization Settings', 'ORGANIZATION', TRUE, 'FLYWAY_ORG_03');
