-- Reading actual log times/calculated presence requires a new explicit grant;
-- existing schedule-source readers retain their original data access.
INSERT INTO permissions(code,name,module,active) VALUES
    ('attendance.view_schedule_reconciliation','Xem kết quả đối soát nguồn lịch','attendance',true),
    ('attendance.view_schedule_reconciliation_protected','Xem đối soát nguồn lịch đối tượng được bảo vệ','attendance',true);

-- One current correction/day and UNIQUE(correction_id,input_key) already enforce
-- one current calculation. Avoid DISTINCT preventing ID predicates from pushing down.
CREATE OR REPLACE VIEW current_schedule_source_reconciliations AS
    SELECT r.* FROM schedule_source_reconciliations r
    JOIN current_schedule_source_corrections c ON c.id=r.correction_id
    WHERE r.input_key=schedule_reconciliation_input_key(c.id);
