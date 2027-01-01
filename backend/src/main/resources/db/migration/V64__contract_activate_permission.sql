-- Manual Activate only. Expire and scheduler remain closed; no default grant.
INSERT INTO permissions(code, name, module, active, created_by)
VALUES ('contract.activate', 'Activate a finalized contract', 'contract', TRUE, 'FLYWAY_CONTRACT');
