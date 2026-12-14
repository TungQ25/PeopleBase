-- Additive availability for new immutable WorkSchedule revisions. Existing assignments
-- continue to pin their exact revision; adopting a revision is an explicit employee change.
ALTER TABLE work_schedules ADD COLUMN available_from DATE
    CHECK (available_from IS NULL OR isfinite(available_from));
INSERT INTO permissions(code,name,module,active) VALUES
    ('attendance.manage_schedule_protected','Thay đổi lịch cho đối tượng được bảo vệ','attendance',TRUE);

CREATE FUNCTION require_schedule_revision_availability() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE available DATE;
BEGIN
    SELECT available_from INTO available FROM work_schedules WHERE id=NEW.schedule_id FOR SHARE;
    IF available IS NOT NULL AND NEW.effective_from < available THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Assignment starts before WorkSchedule revision availability';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER schedule_assignment_availability BEFORE INSERT ON employee_schedule_assignments
    FOR EACH ROW EXECUTE FUNCTION require_schedule_revision_availability();
