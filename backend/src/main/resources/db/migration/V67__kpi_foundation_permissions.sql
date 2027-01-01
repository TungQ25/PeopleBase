-- Owner 28/12/2026: independent ORGANIZATION configuration permissions, no default grants.
-- V3 permits two segments. Preserve that grammar and allow only these three approved exceptions.
ALTER TABLE permissions DROP CONSTRAINT permissions_code_check;
ALTER TABLE permissions ADD CONSTRAINT permissions_code_check CHECK (
    code ~ '^[a-z][a-z0-9_]*[.][a-z][a-z0-9_]*$'
    OR code IN ('kpi.cycle.manage','kpi.definition.manage','kpi.policy.manage')
);
INSERT INTO permissions(code,name,module,active,created_by) VALUES
('kpi.cycle.manage','Manage KPI cycle configuration','kpi',TRUE,'FLYWAY_KPI'),
('kpi.definition.manage','Manage KPI definition revisions','kpi',TRUE,'FLYWAY_KPI'),
('kpi.policy.manage','Manage KPI policy revisions','kpi',TRUE,'FLYWAY_KPI');
