-- Owner approved Reports Completion: one nonSELF report permission; no grants or bindings.
INSERT INTO permissions(code,name,module,active,created_by)
VALUES('kpi.view_report','View scoped KPI performance and bonus reports','kpi',TRUE,'FLYWAY_KPI_REPORT');
