-- A later source correction must invalidate calculated correction versions too.
ALTER TABLE schedule_source_invalidations ADD COLUMN reconciliation_run_id BIGINT;
ALTER TABLE schedule_source_invalidations DROP CONSTRAINT schedule_source_invalidations_check;
ALTER TABLE schedule_source_invalidations ADD CONSTRAINT ck_schedule_invalidation_target
    CHECK(num_nonnulls(result_id,match_id,reconciliation_run_id)=1);
ALTER TABLE schedule_source_invalidations ADD CONSTRAINT fk_schedule_invalidation_run
    FOREIGN KEY(reconciliation_run_id,employee_id,work_date) REFERENCES schedule_source_reconciliations(id,employee_id,work_date);
ALTER TABLE schedule_source_invalidations ADD CONSTRAINT uk_schedule_invalidation_run UNIQUE(correction_id,reconciliation_run_id);
CREATE INDEX idx_schedule_invalidation_run ON schedule_source_invalidations(reconciliation_run_id) WHERE reconciliation_run_id IS NOT NULL;
CREATE INDEX idx_reconciliation_employee_day ON schedule_source_reconciliations(employee_id,work_date,correction_id DESC,revision_no DESC);
CREATE INDEX idx_reconciliation_matches_log ON schedule_source_reconciliation_matches(log_id,run_id);
CREATE OR REPLACE VIEW pending_schedule_source_reconciliation AS
    SELECT v.id,v.correction_id,v.employee_id,v.work_date,v.issue_id,v.result_id,v.match_id,v.created_at,
        i.state,i.blocking,v.reconciliation_run_id FROM schedule_source_invalidations v
    JOIN attendance_issues i ON i.id=v.issue_id WHERE i.state='OPEN' AND i.blocking;

-- Keep moved/voided input in the old day's lineage even when its effective date
-- has moved elsewhere and no legacy V7 match was ever written for it.
CREATE OR REPLACE FUNCTION schedule_reconciliation_inputs(source_id BIGINT)
RETURNS TABLE(log_id BIGINT,log_revision_id BIGINT,event_type VARCHAR,event_at TIMESTAMPTZ,
              voided BOOLEAN,excluded BOOLEAN) LANGUAGE sql STABLE AS $$
    SELECT l.id,r.id,l.event_type,coalesce(r.event_at,l.event_at),coalesce(r.is_voided,false),
        EXISTS(SELECT 1 FROM attendance_issues i WHERE i.log_id=l.id AND i.state='RESOLVED'
            AND i.resolution='ATTENDANCE_CORRECTION')
    FROM schedule_source_corrections c JOIN attendance_logs l ON l.employee_id=c.employee_id
    LEFT JOIN LATERAL(SELECT * FROM attendance_log_revisions v WHERE v.log_id=l.id
        ORDER BY revision_no DESC LIMIT 1) r ON true
    WHERE c.id=source_id AND (
        (coalesce(r.event_at,l.event_at)>=c.work_date::TIMESTAMP AT TIME ZONE c.business_timezone
         AND coalesce(r.event_at,l.event_at)<(c.work_date+1)::TIMESTAMP AT TIME ZONE c.business_timezone)
        OR EXISTS(SELECT 1 FROM attendance_log_matches m JOIN scheduled_shifts s ON s.id=m.scheduled_shift_id
            WHERE m.log_id=l.id AND s.employee_id=c.employee_id AND s.work_date=c.work_date)
        OR EXISTS(SELECT 1 FROM schedule_source_reconciliation_matches m JOIN schedule_source_reconciliations old_run ON old_run.id=m.run_id
            WHERE m.log_id=l.id AND old_run.employee_id=c.employee_id AND old_run.work_date=c.work_date))
    ORDER BY l.id
$$;
