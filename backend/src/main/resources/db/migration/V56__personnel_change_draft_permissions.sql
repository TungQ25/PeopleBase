-- Catalog only. No Management Level or Role receives either permission by default.
INSERT INTO permissions(code, name, module, active, created_by)
VALUES ('personnel_change.create', 'Create personnel change draft', 'LIFECYCLE', TRUE, 'FLYWAY_PERSONNEL_CHANGE'),
       ('personnel_change.update_draft', 'Update own personnel change draft', 'LIFECYCLE', TRUE, 'FLYWAY_PERSONNEL_CHANGE');
