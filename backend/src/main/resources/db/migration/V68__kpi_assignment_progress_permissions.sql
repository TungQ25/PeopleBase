-- Owner approved 28/12/2026. No role/management-level/default grants.
INSERT INTO permissions(code,name,module,active,created_by) VALUES
('kpi.progress_self','Report own KPI progress','kpi',TRUE,'FLYWAY_KPI'),
('kpi.progress_for_others','Report KPI progress on behalf','kpi',TRUE,'FLYWAY_KPI'),
('kpi.view_protected','Read protected KPI assignment and progress','kpi',TRUE,'FLYWAY_KPI'),
('kpi.update_protected','Write protected KPI assignment and progress','kpi',TRUE,'FLYWAY_KPI');
