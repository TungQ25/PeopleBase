-- INT-04 Owner-approved schema. No legacy proof backfill or frozen source changes.
CREATE FUNCTION contract_expiration_terms(c contracts) RETURNS jsonb LANGUAGE sql IMMUTABLE SET timezone='UTC' AS $$
 SELECT to_jsonb(c)-ARRAY['status','version','updated_at','updated_by_id','effective_period']
$$;
CREATE FUNCTION contract_audit_terms(data jsonb) RETURNS jsonb LANGUAGE sql IMMUTABLE SET timezone='UTC' AS $$
 SELECT (data-ARRAY['status','version','updated_at','updated_by_id','effective_period']) || jsonb_build_object(
  'created_at',(data->>'created_at')::timestamptz,'finalized_at',(data->>'finalized_at')::timestamptz,
  'terminated_at',(data->>'terminated_at')::timestamptz,'cancelled_at',(data->>'cancelled_at')::timestamptz)
$$;
CREATE FUNCTION payroll_contract_record(c contracts) RETURNS jsonb LANGUAGE sql IMMUTABLE SET timezone='UTC' AS $$
 SELECT jsonb_build_object('id',c.id,'version',c.version,'type',c.contract_type,'status',c.status,
   'start',c.start_date,'originalEnd',c.end_date,'terminationDate',c.termination_date)
$$;
CREATE FUNCTION guard_contract_version_lineage() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF OLD.version=9223372036854775807 OR NEW.version IS NULL THEN
  RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='Invalid Contract version lineage';
 END IF;
 IF NEW.version=OLD.version THEN NEW.version:=OLD.version+1;
 ELSIF NEW.version<>OLD.version+1 THEN
  RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='Contract version reset or gap';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER contract_00_version_lineage BEFORE UPDATE ON contracts
 FOR EACH ROW EXECUTE FUNCTION guard_contract_version_lineage();

CREATE TABLE contract_expiration_evidence (
 contract_id bigint PRIMARY KEY REFERENCES contracts(id) ON DELETE RESTRICT, employee_id bigint NOT NULL,
 schema_version smallint NOT NULL CHECK(schema_version=1),
 previous_version bigint NOT NULL CHECK(previous_version>=0 AND previous_version<9223372036854775807),
 resulting_version bigint NOT NULL CHECK(resulting_version=previous_version+1),
 previous_status text NOT NULL CHECK(previous_status='ACTIVE'),
 resulting_status text NOT NULL CHECK(resulting_status='EXPIRED'),
 audit_id bigint NOT NULL UNIQUE REFERENCES audit_logs(id) ON DELETE RESTRICT,
 commencement_audit_id bigint NOT NULL REFERENCES audit_logs(id) ON DELETE RESTRICT,
 actor_id bigint NOT NULL REFERENCES user_accounts(id) ON DELETE RESTRICT,
 occurred_at timestamptz NOT NULL CHECK(isfinite(occurred_at)),
 business_date date NOT NULL CHECK(isfinite(business_date) AND business_date>original_end_date),
 business_timezone text NOT NULL CHECK(btrim(business_timezone)<>''),
 settings_revision bigint NOT NULL CHECK(settings_revision>=0),
 original_end_date date NOT NULL CHECK(isfinite(original_end_date)),
 effective_expiration_date date GENERATED ALWAYS AS (original_end_date+1) STORED CHECK(isfinite(effective_expiration_date)),
 before_terms jsonb NOT NULL CHECK(jsonb_typeof(before_terms)='object'),
 after_terms jsonb NOT NULL CHECK(after_terms=before_terms),
 FOREIGN KEY(contract_id,employee_id) REFERENCES contracts(id,employee_id) ON DELETE RESTRICT
);
CREATE TABLE payroll_contract_lineage_attestations (
 snapshot_id bigint NOT NULL REFERENCES payroll_snapshot_manifests(snapshot_id) ON DELETE RESTRICT,
 contract_id bigint NOT NULL,employee_id bigint NOT NULL,
 contract_version bigint NOT NULL CHECK(contract_version>=0),
 schema_version smallint NOT NULL CHECK(schema_version=1),
 source_terms jsonb NOT NULL CHECK(jsonb_typeof(source_terms)='object'),
 captured_at timestamptz NOT NULL DEFAULT clock_timestamp() CHECK(isfinite(captured_at)),
 PRIMARY KEY(snapshot_id,contract_id),
 FOREIGN KEY(contract_id,employee_id) REFERENCES contracts(id,employee_id) ON DELETE RESTRICT
);
CREATE FUNCTION guard_contract_proof_insert() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP<>'INSERT' OR pg_trigger_depth()<>2 THEN
  RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='Contract proof is trigger-owned and immutable';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER proof_guard BEFORE INSERT OR UPDATE OR DELETE ON contract_expiration_evidence
 FOR EACH ROW EXECUTE FUNCTION guard_contract_proof_insert();
CREATE TRIGGER proof_guard BEFORE INSERT OR UPDATE OR DELETE ON payroll_contract_lineage_attestations
 FOR EACH ROW EXECUTE FUNCTION guard_contract_proof_insert();
CREATE TRIGGER no_truncate BEFORE TRUNCATE ON contract_expiration_evidence
 FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER no_truncate BEFORE TRUNCATE ON payroll_contract_lineage_attestations
 FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();
REVOKE INSERT,UPDATE,DELETE,TRUNCATE ON contract_expiration_evidence,payroll_contract_lineage_attestations FROM PUBLIC;

CREATE FUNCTION record_contract_expiration_evidence() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE a audit_logs; s organization_settings; commencement bigint; n bigint;
BEGIN
 IF OLD.status<>'ACTIVE' OR NEW.status<>'EXPIRED' THEN RETURN NULL; END IF;
 IF contract_expiration_terms(OLD) IS DISTINCT FROM contract_expiration_terms(NEW)
   OR NEW.effective_period IS DISTINCT FROM OLD.effective_period OR NEW.version<>OLD.version+1
   OR OLD.end_date IS NULL OR NEW.termination_date IS NOT NULL THEN
  RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='Natural expiry must preserve Contract terms';
 END IF;
 SELECT count(*) INTO n FROM audit_logs x WHERE x.entity_type='Contract' AND x.entity_id=NEW.id
   AND x.action='EXPIRE' AND x.actor_id=NEW.updated_by_id AND x.xmin=pg_current_xact_id()::xid
   AND contract_audit_terms(x.before_data)=contract_expiration_terms(OLD) AND x.before_data->>'status'='ACTIVE'
   AND contract_audit_terms(x.after_data)=contract_expiration_terms(NEW) AND x.after_data->>'status'='EXPIRED';
 IF n<>1 THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='Missing or ambiguous EXPIRE audit'; END IF;
 SELECT x.* INTO STRICT a FROM audit_logs x WHERE x.entity_type='Contract' AND x.entity_id=NEW.id
   AND x.action='EXPIRE' AND x.actor_id=NEW.updated_by_id AND x.xmin=pg_current_xact_id()::xid;
 SELECT x.* INTO STRICT s FROM organization_settings x WHERE x.approved_at<=a.occurred_at AT TIME ZONE 'UTC'
   AND daterange(x.effective_from,x.effective_to,'[)') @> ((a.occurred_at AT TIME ZONE 'UTC') AT TIME ZONE x.business_timezone)::date;
 SELECT min(x.id) INTO commencement FROM audit_logs x WHERE x.entity_type='Contract' AND x.entity_id=NEW.id
   AND x.action IN ('FINALIZE','ACTIVATE') AND x.after_data->>'status'='ACTIVE' AND x.id<a.id
   AND contract_audit_terms(x.after_data)=contract_expiration_terms(OLD)
   AND EXISTS(SELECT FROM organization_settings historical WHERE historical.approved_at<=x.occurred_at AT TIME ZONE 'UTC'
     AND daterange(historical.effective_from,historical.effective_to,'[)') @>
       ((x.occurred_at AT TIME ZONE 'UTC') AT TIME ZONE historical.business_timezone)::date
     AND ((x.occurred_at AT TIME ZONE 'UTC') AT TIME ZONE historical.business_timezone)::date<=OLD.end_date);
 IF commencement IS NULL THEN RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='Missing actual Contract commencement'; END IF;
 INSERT INTO contract_expiration_evidence(contract_id,employee_id,schema_version,previous_version,resulting_version,
  previous_status,resulting_status,audit_id,commencement_audit_id,actor_id,occurred_at,business_date,business_timezone,
  settings_revision,original_end_date,before_terms,after_terms)
 VALUES(NEW.id,NEW.employee_id,1,OLD.version,NEW.version,'ACTIVE','EXPIRED',a.id,commencement,a.actor_id,
  a.occurred_at AT TIME ZONE 'UTC',((a.occurred_at AT TIME ZONE 'UTC') AT TIME ZONE s.business_timezone)::date,
  s.business_timezone,s.revision,OLD.end_date,contract_expiration_terms(OLD),contract_expiration_terms(NEW));
 RETURN NULL;
END $$;
-- Alphabetically after V6 contract_audit; never replace that sole event producer.
CREATE TRIGGER contract_expiration_proof AFTER UPDATE ON contracts
 FOR EACH ROW EXECUTE FUNCTION record_contract_expiration_evidence();
CREATE FUNCTION check_contract_expiration_reason() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF (SELECT count(*) FROM audit_logs a JOIN audit_logs r ON r.entity_type='ContractExpirationReason' AND r.entity_id=a.id
    AND r.action='RECORD_REASON' AND r.actor_id=a.actor_id AND r.occurred_at=a.occurred_at
    AND r.actor_username=a.actor_username AND nullif(btrim(r.reason),'') IS NOT NULL WHERE a.id=NEW.audit_id)<>1 THEN
  RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='Expiry evidence requires exact committed reason';
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER proof_complete AFTER INSERT ON contract_expiration_evidence
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_contract_expiration_reason();

CREATE FUNCTION attest_payroll_contract_lineage() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE captured_contract_day jsonb; c contracts;
BEGIN
 FOR captured_contract_day IN SELECT value FROM jsonb_array_elements(convert_from(NEW.source_bytes,'UTF8')::jsonb->'employees') LOOP
  SELECT * INTO STRICT c FROM contracts WHERE id=(captured_contract_day->'contract'->>'id')::bigint;
  IF c.employee_id<>(captured_contract_day->>'employeeId')::bigint OR captured_contract_day->'contract' IS DISTINCT FROM payroll_contract_record(c)
    OR c.finalized_at IS NULL OR NOT coalesce(c.effective_period @> (captured_contract_day->>'date')::date,false) THEN
   RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='Payroll Contract capture differs from live lineage';
  END IF;
  INSERT INTO payroll_contract_lineage_attestations(snapshot_id,contract_id,employee_id,contract_version,schema_version,source_terms)
   VALUES(NEW.snapshot_id,c.id,c.employee_id,c.version,1,contract_expiration_terms(c)) ON CONFLICT DO NOTHING;
 END LOOP;
 IF EXISTS(SELECT FROM payroll_source_references r WHERE r.snapshot_id=NEW.snapshot_id AND r.source_kind='CONTRACT'
   AND NOT EXISTS(SELECT FROM jsonb_array_elements(convert_from(NEW.source_bytes,'UTF8')::jsonb->'employees') d
     WHERE (d->>'employeeId')::bigint=r.employee_id AND (d->'contract'->>'id')::bigint=r.contract_id)) THEN
  RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='Payroll Contract reference requires captured Contract lineage';
 END IF;
 IF (SELECT count(*)<>count(DISTINCT ((d->>'employeeId')::bigint,(d->>'date')::date))
   FROM jsonb_array_elements(convert_from(NEW.source_bytes,'UTF8')::jsonb->'employees') d) THEN
  RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='Payroll Contract day capture is ambiguous';
 END IF;
 RETURN NULL;
END $$;
CREATE TRIGGER payroll_manifest_contract_lineage AFTER INSERT ON payroll_snapshot_manifests
 FOR EACH ROW EXECUTE FUNCTION attest_payroll_contract_lineage();

CREATE FUNCTION payroll_contract_source_equivalent(target bigint,employee bigint,source_day date,frozen jsonb)
 RETURNS boolean LANGUAGE plpgsql STABLE AS $$
DECLARE c contracts; e contract_expiration_evidence; w payroll_contract_lineage_attestations;
BEGIN
 IF target IS NULL OR employee IS NULL OR source_day IS NULL OR jsonb_typeof(frozen)<>'object' THEN RETURN false; END IF;
 IF (SELECT count(*) FROM payroll_snapshot_manifests m,
   LATERAL jsonb_array_elements(convert_from(m.source_bytes,'UTF8')::jsonb->'employees') d
   WHERE m.snapshot_id=target AND (d->>'employeeId')::bigint=employee AND (d->>'date')::date=source_day
     AND d->'contract'=frozen)<>1 THEN RETURN false; END IF;
 SELECT * INTO c FROM contracts WHERE id=(frozen->>'id')::bigint AND employee_id=employee;
 IF NOT FOUND OR c.finalized_at IS NULL OR NOT coalesce(c.effective_period @> source_day,false) THEN RETURN false; END IF;
 IF payroll_contract_record(c)=frozen THEN RETURN true; END IF;
 IF c.status<>'EXPIRED' OR frozen->>'status'<>'ACTIVE' OR c.termination_date IS NOT NULL
   OR c.end_date IS NULL OR (frozen->>'version')::bigint<>c.version-1
   OR frozen-'status'-'version' IS DISTINCT FROM payroll_contract_record(c)-'status'-'version' THEN RETURN false; END IF;
 SELECT * INTO e FROM contract_expiration_evidence WHERE contract_id=c.id AND employee_id=employee AND schema_version=1;
 IF NOT FOUND THEN RETURN false; END IF;
 SELECT * INTO w FROM payroll_contract_lineage_attestations WHERE snapshot_id=target AND contract_id=c.id
   AND employee_id=employee AND schema_version=1;
 IF NOT FOUND THEN RETURN false; END IF;
 RETURN w.contract_version=e.previous_version AND e.previous_version=(frozen->>'version')::bigint
   AND e.resulting_version=c.version AND e.before_terms=w.source_terms AND e.after_terms=contract_expiration_terms(c)
   AND e.original_end_date=c.end_date AND source_day BETWEEN c.start_date AND e.original_end_date
   AND EXISTS(SELECT FROM audit_logs a WHERE a.id=e.audit_id AND a.entity_type='Contract' AND a.entity_id=c.id
     AND a.action='EXPIRE' AND a.actor_id=e.actor_id AND a.occurred_at=e.occurred_at AT TIME ZONE 'UTC'
     AND contract_audit_terms(a.before_data)=e.before_terms AND a.before_data->>'status'='ACTIVE'
     AND contract_audit_terms(a.after_data)=e.after_terms AND a.after_data->>'status'='EXPIRED')
   AND (SELECT count(*) FROM audit_logs r WHERE r.entity_type='ContractExpirationReason' AND r.entity_id=e.audit_id
     AND r.action='RECORD_REASON' AND r.actor_id=e.actor_id AND r.occurred_at=e.occurred_at AT TIME ZONE 'UTC'
     AND nullif(btrim(r.reason),'') IS NOT NULL)=1;
EXCEPTION WHEN data_exception THEN RETURN false;
END $$;
CREATE OR REPLACE FUNCTION payroll_source_changes(target BIGINT)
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
 UNION ALL SELECT DISTINCT 'CONTRACT',bad.employee_id,NULL::bigint,'CONTRACT_CONTEXT_CHANGED' FROM (
 SELECT (d->>'employeeId')::bigint employee_id
 FROM payroll_snapshot_manifests m CROSS JOIN LATERAL jsonb_array_elements(convert_from(m.source_bytes,'UTF8')::jsonb->'employees') d
 WHERE m.snapshot_id=target AND NOT payroll_contract_source_equivalent(target,(d->>'employeeId')::bigint,(d->>'date')::date,d->'contract')
 UNION ALL SELECT r.employee_id FROM payroll_source_references r WHERE r.snapshot_id=target AND r.source_kind='CONTRACT'
  AND NOT EXISTS(SELECT FROM payroll_snapshot_manifests m,
   LATERAL jsonb_array_elements(convert_from(m.source_bytes,'UTF8')::jsonb->'employees') d
   WHERE m.snapshot_id=target AND (d->>'employeeId')::bigint=r.employee_id AND (d->'contract'->>'id')::bigint=r.contract_id)
 ) bad
 UNION ALL SELECT DISTINCT 'COMPENSATION',(d->>'employeeId')::bigint,NULL::bigint,'NEW_COMPENSATION_SOURCE'
 FROM payroll_snapshot_manifests m CROSS JOIN LATERAL jsonb_array_elements(convert_from(m.source_bytes,'UTF8')::jsonb->'employees') d
 JOIN compensation_assignments c ON c.employee_id=(d->>'employeeId')::bigint AND c.effective_period @> (d->>'date')::date
 WHERE m.snapshot_id=target AND NOT EXISTS(SELECT FROM jsonb_array_elements(d->'rates') r WHERE (r->>'id')::bigint=c.id)
 UNION ALL SELECT 'SNAPSHOT',NULL::bigint,NULL::bigint,'SNAPSHOT_MANIFEST_UNVERIFIED'
 FROM payroll_source_snapshots s WHERE s.id=target AND NOT EXISTS(SELECT FROM payroll_snapshot_manifests m WHERE m.snapshot_id=s.id)
 UNION ALL SELECT DISTINCT 'COMPENSATION',employee_id,NULL::bigint,'COMPENSATION_CORRECTION_PROPOSED'
 FROM payroll_source_reconciliations WHERE origin_snapshot_id=target AND jsonb_array_length(payload->'rates')>0
$$;

CREATE OR REPLACE FUNCTION payroll_source_observation_key(target BIGINT) RETURNS TEXT LANGUAGE sql STABLE SET timezone='UTC' AS $$
 SELECT encode(sha256(convert_to((jsonb_build_object('period',jsonb_build_array(p.status,p.workflow_revision,p.input_snapshot_id,p.current_run_id,p.selected_run_id),
   'changes',coalesce((SELECT jsonb_agg(to_jsonb(c) ORDER BY c.kind,c.employee_id,c.reference_id,c.code)
       FROM payroll_source_changes(p.input_snapshot_id) c),'[]'::jsonb),
   'manual',(SELECT coalesce(jsonb_agg(to_jsonb(m) ORDER BY m.id),'[]') FROM payroll_manual_inputs m WHERE m.period_id=p.id),
   'deductions',(SELECT coalesce(jsonb_agg(to_jsonb(d) ORDER BY d.employee_id,d.version_no),'[]') FROM payroll_deduction_inputs d WHERE d.period_id=p.id),
   'overtime',(SELECT coalesce(jsonb_agg(to_jsonb(o) ORDER BY o.detail_id),'[]') FROM overtime_benefit_sources o WHERE p.period_span @> o.work_date
      AND EXISTS(SELECT FROM payroll_plan_assignments a WHERE a.employee_id=o.employee_id AND a.plan_code=p.plan_code AND a.effective_period @> o.work_date)),
   'kpi',(SELECT coalesce(jsonb_agg(to_jsonb(b) ORDER BY b.proposal_id),'[]') FROM kpi_approved_bonus_sources b WHERE b.payout_period_code=p.code),
   'compensation',(SELECT coalesce(jsonb_agg(to_jsonb(c) ORDER BY c.id),'[]') FROM compensation_assignments c WHERE c.effective_period && p.period_span
      AND EXISTS(SELECT FROM payroll_plan_assignments a WHERE a.employee_id=c.employee_id AND a.plan_code=p.plan_code AND a.effective_period && p.period_span)),
   'attendance',(SELECT coalesce(jsonb_agg(jsonb_build_array(d.employee_id,d.work_date,d.period_version_id,v.version_no,a.state,a.current_finalized_version_no)
       ORDER BY d.employee_id,d.work_date),'[]') FROM payroll_snapshot_attendance_days d JOIN attendance_period_versions v ON v.id=d.period_version_id
       JOIN attendance_periods a ON a.id=v.period_id WHERE d.snapshot_id=p.input_snapshot_id),
   'leave',(SELECT coalesce(jsonb_agg(to_jsonb(l) ORDER BY l.request_id,l.original_shift_id),'[]') FROM leave_workflow_slots l
       WHERE p.period_span @> l.work_date AND EXISTS(SELECT FROM payroll_plan_assignments a
           WHERE a.employee_id=l.employee_id AND a.plan_code=p.plan_code AND a.effective_period @> l.work_date)),
   'corrections',(SELECT coalesce(jsonb_agg(jsonb_build_array(c.id,c.employee_id,c.revision_no,c.source_fingerprint) ORDER BY c.id),'[]')
       FROM payroll_source_reconciliations c WHERE c.period_id=p.id)) ||
   coalesce((SELECT jsonb_build_object('invalidContractLineage',v) FROM (SELECT (SELECT jsonb_agg(jsonb_build_array(employee_id,source_day,current_data) ORDER BY employee_id,source_day,current_data::text)
 FROM (
  SELECT (d->>'employeeId')::bigint employee_id,(d->>'date')::date source_day,to_jsonb(c) current_data
  FROM payroll_snapshot_manifests m CROSS JOIN LATERAL jsonb_array_elements(convert_from(m.source_bytes,'UTF8')::jsonb->'employees') d
  LEFT JOIN contracts c ON c.id=(d->'contract'->>'id')::bigint WHERE m.snapshot_id=p.input_snapshot_id
   AND NOT payroll_contract_source_equivalent(m.snapshot_id,(d->>'employeeId')::bigint,(d->>'date')::date,d->'contract')
  UNION ALL SELECT r.employee_id,NULL::date,to_jsonb(c) FROM payroll_source_references r LEFT JOIN contracts c ON c.id=r.contract_id
  WHERE r.snapshot_id=p.input_snapshot_id AND r.source_kind='CONTRACT' AND NOT EXISTS(
   SELECT FROM payroll_snapshot_manifests m,LATERAL jsonb_array_elements(convert_from(m.source_bytes,'UTF8')::jsonb->'employees') d
   WHERE m.snapshot_id=r.snapshot_id AND (d->>'employeeId')::bigint=r.employee_id AND (d->'contract'->>'id')::bigint=r.contract_id)
 ) invalid) v) details WHERE v IS NOT NULL),'{}'::jsonb))::text,'UTF8')),'hex')
 FROM payroll_periods p WHERE p.id=target
$$;
