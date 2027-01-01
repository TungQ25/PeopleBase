-- Command permission only. No default grant.
INSERT INTO permissions(code, name, module, active, created_by)
VALUES ('contract.terminate', 'Terminate an effective contract', 'contract', TRUE, 'FLYWAY_CONTRACT');
