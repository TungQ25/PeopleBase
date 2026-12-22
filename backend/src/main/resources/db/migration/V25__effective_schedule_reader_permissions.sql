-- Historical/current source access is separate from the future-only preview grant.
INSERT INTO permissions(code,name,module,active) VALUES
    ('attendance.view_schedule_source','Xem nguồn lịch hiệu lực và lịch sử','attendance',TRUE),
    ('attendance.view_schedule_source_protected','Xem nguồn lịch đối tượng được bảo vệ','attendance',TRUE);
