-- Catalog only. Scope is checked by the command; grants are configured separately.
INSERT INTO permissions(code, name, module, active, created_by)
VALUES ('contract.create', 'Create contract drafts', 'contract', TRUE, 'FLYWAY_CONTRACT_DRAFT'),
       ('contract.update_draft', 'Update contract drafts', 'contract', TRUE, 'FLYWAY_CONTRACT_DRAFT');
