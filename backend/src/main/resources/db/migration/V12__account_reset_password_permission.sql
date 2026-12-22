-- Owner-approved capability. Catalog data only; V1-V11 and the schema remain unchanged.
-- No Role or Management Level is granted this capability by default.
INSERT INTO permissions(code, name, module, active)
VALUES ('account.reset_password', 'Admin reset password', 'account', TRUE)
ON CONFLICT (code) DO NOTHING;
