INSERT INTO permissions(code,name,module,active) VALUES
    ('attendance.manage_policy','Quản lý phiên bản Attendance Policy','attendance',true),
    ('attendance.manage_policy_protected','Quản lý Attendance Policy cho đối tượng được bảo vệ','attendance',true);

LOCK TABLE attendance_policy_versions IN SHARE ROW EXCLUSIVE MODE;

-- Policy content/approval is immutable; only effective_to may close. V29 fingerprints
-- included the complete row, so retain its original image to keep existing run keys
-- byte-for-byte compatible when a prospective successor closes the old interval.
-- Effective coverage still uses the live PERIOD FK and the date predicate below.
CREATE TABLE attendance_policy_source_images (
    policy_id BIGINT PRIMARY KEY REFERENCES attendance_policy_versions(id) ON DELETE RESTRICT,
    source_image JSONB NOT NULL CHECK(jsonb_typeof(source_image)='object'
        AND (source_image->>'id')::BIGINT=policy_id)
);
INSERT INTO attendance_policy_source_images(policy_id,source_image)
    SELECT id,to_jsonb(p) FROM attendance_policy_versions p;

CREATE FUNCTION capture_attendance_policy_source_image() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO attendance_policy_source_images(policy_id,source_image) VALUES(NEW.id,to_jsonb(NEW));
    RETURN NEW;
END $$;
CREATE TRIGGER attendance_policy_source_image AFTER INSERT ON attendance_policy_versions
    FOR EACH ROW EXECUTE FUNCTION capture_attendance_policy_source_image();
CREATE TRIGGER attendance_policy_image_immutable BEFORE UPDATE OR DELETE ON attendance_policy_source_images
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER attendance_policy_image_no_truncate BEFORE TRUNCATE ON attendance_policy_source_images
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();

CREATE OR REPLACE FUNCTION schedule_reconciliation_input_key(source_id BIGINT) RETURNS TEXT LANGUAGE sql STABLE AS $$
    SELECT md5(jsonb_build_object(
        'source',c.id,'employee',jsonb_build_array(e.actual_join_date,e.onboarding_closed_at),
        'logs',(SELECT coalesce(jsonb_agg(to_jsonb(i) ORDER BY i.log_id),'[]') FROM schedule_reconciliation_inputs(c.id) i),
        'status',(SELECT coalesce(jsonb_agg(to_jsonb(s) ORDER BY s.id),'[]') FROM employee_status_periods s
            WHERE s.employee_id=c.employee_id AND s.effective_period @> c.work_date),
        'policy',(SELECT coalesce(jsonb_agg(i.source_image ORDER BY p.id),'[]') FROM attendance_policy_versions p
            JOIN attendance_policy_source_images i ON i.policy_id=p.id WHERE p.effective_period @> c.work_date),
        'lifecycle',(SELECT coalesce(jsonb_agg(jsonb_build_array(w.id,w.status,w.effective_date,r.approved_last_working_date)
            ORDER BY w.id),'[]') FROM workflow_requests w LEFT JOIN resignation_requests r ON r.request_id=w.id
            WHERE w.target_employee_id=c.employee_id AND w.request_type IN ('PERSONNEL_CHANGE','TEMPORARY_INACTIVE','RESIGNATION'))
    )::TEXT) FROM schedule_source_corrections c JOIN employees e ON e.id=c.employee_id WHERE c.id=source_id
$$;
