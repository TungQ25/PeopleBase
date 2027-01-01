-- Catalog only. Existing role and management-level bindings remain unchanged.
INSERT INTO permissions(code, name, module, active, created_by)
VALUES ('contract.renew', 'Create contract renewal drafts', 'contract', TRUE, 'FLYWAY_CONTRACT_RENEWAL');
