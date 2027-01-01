-- Add the two independent command permissions without granting either.
INSERT INTO permissions(code, name, module, active, created_by)
VALUES ('contract.return_to_draft', 'Return a pending contract to draft', 'contract', TRUE, 'FLYWAY_CONTRACT'),
       ('contract.cancel', 'Cancel a contract before it takes effect', 'contract', TRUE, 'FLYWAY_CONTRACT');
