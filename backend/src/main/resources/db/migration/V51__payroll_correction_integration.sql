INSERT INTO permissions(code,name,module,active) VALUES
 ('payroll.reconcile_sources','Đối soát thay đổi nguồn lương','payroll',true);

CREATE FUNCTION payroll_source_changes(target BIGINT)
RETURNS TABLE(kind TEXT,employee_id BIGINT,reference_id BIGINT,code TEXT) LANGUAGE sql STABLE AS $$
 SELECT 'ATTENDANCE',d.employee_id,NULL::bigint,'ATTENDANCE_VERSION_CHANGED' FROM payroll_snapshot_attendance_days d
 JOIN attendance_period_versions v ON v.id=d.period_version_id JOIN attendance_periods p ON p.id=v.period_id
 WHERE d.snapshot_id=target AND (p.state<>'FINALIZED' OR p.current_finalized_version_no<>v.version_no)
 UNION ALL SELECT r.source_kind::text,r.employee_id,r.id,
 CASE r.source_kind WHEN 'PAID_OT' THEN 'OT_VERSION_OR_RIGHT_CHANGED' WHEN 'KPI_BONUS' THEN 'KPI_APPROVAL_CHANGED'
   WHEN 'DEDUCTION' THEN 'DEDUCTION_VERSION_CHANGED' WHEN 'LEAVE' THEN 'LEAVE_VERSION_CHANGED'
   WHEN 'COMPENSATION' THEN 'COMPENSATION_CHANGED' ELSE 'SOURCE_CHANGED' END
 FROM payroll_source_references r WHERE r.snapshot_id=target AND (
   (r.source_kind='PAID_OT' AND NOT EXISTS(SELECT FROM overtime_payroll_sources o WHERE o.detail_id=r.ot_detail_id
     AND o.confirmation_id=r.ot_confirmation_id AND o.posting_id=r.ot_posting_id))
   OR (r.source_kind='KPI_BONUS' AND NOT EXISTS(SELECT FROM kpi_approved_bonus_sources b
     WHERE b.proposal_id=r.bonus_proposal_id AND b.proposal_version_no=r.bonus_version_no))
   OR (r.source_kind='LEAVE' AND NOT EXISTS(SELECT FROM leave_effective_slots l WHERE l.request_id=r.leave_request_id
     AND l.scheduled_shift_id=r.scheduled_shift_id AND l.work_date=r.work_date))
   OR (r.source_kind='DEDUCTION' AND EXISTS(SELECT FROM payroll_deduction_inputs d WHERE d.period_id=r.period_id
     AND d.employee_id=r.employee_id AND d.version_no>r.deduction_version_no))
   OR (r.source_kind='COMPENSATION' AND NOT EXISTS(SELECT FROM compensation_assignments c
     WHERE c.id=r.compensation_id AND c.effective_period @> r.compensation_span)))
 UNION ALL SELECT 'PAID_OT',o.employee_id,NULL::bigint,'NEW_OT_SOURCE' FROM overtime_payroll_sources o
 JOIN payroll_source_snapshots s ON s.id=target JOIN payroll_periods p ON p.id=s.period_id AND p.period_span @> o.work_date
 WHERE NOT EXISTS(SELECT FROM payroll_source_references r WHERE r.snapshot_id=target AND r.ot_detail_id=o.detail_id)
   AND EXISTS(SELECT FROM payroll_plan_assignments a WHERE a.employee_id=o.employee_id AND a.plan_code=p.plan_code AND a.effective_period @> o.work_date)
 UNION ALL SELECT 'KPI_BONUS',b.employee_id,NULL::bigint,'NEW_KPI_SOURCE' FROM kpi_approved_bonus_sources b
 JOIN payroll_periods p ON p.code=b.payout_period_code JOIN payroll_source_snapshots s ON s.period_id=p.id AND s.id=target
 WHERE NOT EXISTS(SELECT FROM payroll_source_references r WHERE r.snapshot_id=target AND r.bonus_proposal_id=b.proposal_id)
 UNION ALL SELECT 'MANUAL',m.employee_id,NULL::bigint,'NEW_MANUAL_INPUT' FROM payroll_manual_inputs m
 JOIN payroll_source_snapshots s ON s.period_id=m.period_id AND s.id=target
 WHERE NOT EXISTS(SELECT FROM payroll_source_references r WHERE r.snapshot_id=target AND r.manual_input_id=m.id)
 UNION ALL SELECT DISTINCT 'LEAVE',l.employee_id,NULL::bigint,'LEAVE_CORRECTION_CHANGED' FROM leave_shift_corrections c
 JOIN leave_requests l ON l.request_id=c.request_id JOIN payroll_source_references r ON r.leave_request_id=l.request_id AND r.snapshot_id=target
 JOIN payroll_source_snapshots s ON s.id=target WHERE c.recorded_at>s.sealed_at
 UNION ALL SELECT DISTINCT 'EMPLOYMENT',(d->>'employeeId')::bigint,NULL::bigint,'EMPLOYMENT_CONTEXT_CHANGED'
 FROM payroll_snapshot_manifests m CROSS JOIN LATERAL jsonb_array_elements(convert_from(m.source_bytes,'UTF8')::jsonb->'employees') d
 JOIN employees e ON e.id=(d->>'employeeId')::bigint
 WHERE m.snapshot_id=target AND (e.actual_join_date IS NULL OR e.actual_join_date>(d->>'date')::date
   OR e.termination_date<(d->>'date')::date OR e.onboarding_closed_at IS NOT NULL
   OR NOT EXISTS(SELECT FROM employee_assignments a WHERE a.id=(d->'placement'->>'id')::bigint
      AND a.employee_id=e.id AND a.effective_period @> (d->>'date')::date)
   OR NOT EXISTS(SELECT FROM employee_status_periods p WHERE p.id=(d->>'statusPeriodId')::bigint
      AND p.employee_id=e.id AND p.status='ACTIVE' AND p.effective_period @> (d->>'date')::date))
 UNION ALL SELECT DISTINCT 'COMPENSATION',(d->>'employeeId')::bigint,NULL::bigint,'COMPENSATION_CHANGED'
 FROM payroll_snapshot_manifests m CROSS JOIN LATERAL jsonb_array_elements(convert_from(m.source_bytes,'UTF8')::jsonb->'employees') d
 CROSS JOIN LATERAL jsonb_array_elements(d->'rates') captured_rate(value)
 WHERE m.snapshot_id=target AND NOT EXISTS(SELECT FROM compensation_assignments c
   WHERE c.id=(captured_rate.value->>'id')::bigint AND c.employee_id=(d->>'employeeId')::bigint
     AND c.rate=(captured_rate.value->>'amount')::numeric AND c.effective_period @> (d->>'date')::date)
$$;

CREATE FUNCTION payroll_source_observation_key(target BIGINT) RETURNS TEXT LANGUAGE sql STABLE SET timezone='UTC' AS $$
 SELECT encode(sha256(convert_to(jsonb_build_object('period',jsonb_build_array(p.status,p.workflow_revision,p.input_snapshot_id,p.current_run_id,p.selected_run_id),
   'changes',coalesce((SELECT jsonb_agg(to_jsonb(c) ORDER BY c.kind,c.employee_id,c.reference_id,c.code)
       FROM payroll_source_changes(p.input_snapshot_id) c),'[]'::jsonb),
   'manual',(SELECT coalesce(jsonb_agg(to_jsonb(m) ORDER BY m.id),'[]') FROM payroll_manual_inputs m WHERE m.period_id=p.id),
   'deductions',(SELECT coalesce(jsonb_agg(to_jsonb(d) ORDER BY d.employee_id,d.version_no),'[]') FROM payroll_deduction_inputs d WHERE d.period_id=p.id),
   'overtime',(SELECT coalesce(jsonb_agg(to_jsonb(o) ORDER BY o.detail_id),'[]') FROM overtime_benefit_sources o WHERE p.period_span @> o.work_date
      AND EXISTS(SELECT FROM payroll_plan_assignments a WHERE a.employee_id=o.employee_id AND a.plan_code=p.plan_code AND a.effective_period @> o.work_date)),
   'kpi',(SELECT coalesce(jsonb_agg(to_jsonb(b) ORDER BY b.proposal_id),'[]') FROM kpi_approved_bonus_sources b WHERE b.payout_period_code=p.code),
   'compensation',(SELECT coalesce(jsonb_agg(to_jsonb(c) ORDER BY c.id),'[]') FROM compensation_assignments c WHERE c.effective_period && p.period_span
      AND EXISTS(SELECT FROM payroll_plan_assignments a WHERE a.employee_id=c.employee_id AND a.plan_code=p.plan_code AND a.effective_period && p.period_span)))::text,'UTF8')),'hex')
 FROM payroll_periods p WHERE p.id=target
$$;
CREATE TABLE payroll_source_observations (
 request_key UUID PRIMARY KEY, period_id BIGINT NOT NULL REFERENCES payroll_periods(id),
 snapshot_id BIGINT,run_id BIGINT,actor_id BIGINT NOT NULL REFERENCES user_accounts(id),
 payload JSONB NOT NULL,result JSONB NOT NULL,fingerprint TEXT NOT NULL CHECK(length(fingerprint)=64),
 recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
 FOREIGN KEY(snapshot_id,period_id) REFERENCES payroll_source_snapshots(id,period_id),
 FOREIGN KEY(run_id,period_id) REFERENCES payroll_runs(id,period_id)
);
CREATE TRIGGER immutable BEFORE UPDATE OR DELETE ON payroll_source_observations FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER no_truncate BEFORE TRUNCATE ON payroll_source_observations FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();
