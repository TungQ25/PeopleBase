-- Manual natural Expire, under the approved M04 authority. No default grants or Payroll changes.
INSERT INTO permissions(code, name, module, active, created_by)
VALUES ('contract.expire', 'Confirm natural contract expiration', 'contract', TRUE, 'FLYWAY_CONTRACT');
