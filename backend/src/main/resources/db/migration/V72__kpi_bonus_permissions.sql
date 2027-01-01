-- Owner approved 30/12/2026: financial Bonus actions are distinct from Review, no default grants.
INSERT INTO permissions(code,name,module,active,created_by) VALUES
('kpi.bonus_view','Read KPI bonus amounts and history','kpi',TRUE,'FLYWAY_KPI'),
('kpi.bonus_create','Prepare revise submit and conditionally cancel draft KPI bonus','kpi',TRUE,'FLYWAY_KPI'),
('kpi.bonus_approve','Approve return or reject KPI bonus proposals','kpi',TRUE,'FLYWAY_KPI'),
('kpi.bonus_policy_manage','Manage organization KPI bonus policy drafts and activation','kpi',TRUE,'FLYWAY_KPI');
UPDATE permissions SET name='Read protected KPI assignment progress review and bonus' WHERE code='kpi.view_protected';
UPDATE permissions SET name='Write protected KPI assignment progress review and bonus' WHERE code='kpi.update_protected';
