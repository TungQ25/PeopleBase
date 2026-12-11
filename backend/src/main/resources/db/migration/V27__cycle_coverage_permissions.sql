-- Catalog only: future/current unstarted coverage maintenance on assigned schedules.
-- No Role/Level/account grants; issue resolution keeps its separate repair permission.
INSERT INTO permissions(code,name,module,active) VALUES
    ('attendance.configure_cycle_coverage','Cấu hình coverage Cycle cho lịch đã gán','attendance',TRUE),
    ('attendance.configure_cycle_coverage_protected','Cấu hình coverage Cycle cho đối tượng được bảo vệ','attendance',TRUE);
