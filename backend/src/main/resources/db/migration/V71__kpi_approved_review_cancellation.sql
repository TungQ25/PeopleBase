-- Owner approved 29/12/2026: cancel an APPROVED review before LOCKED without losing approval lineage.
-- Replace only these two Review guards. V10, native decision FKs/history and V70 publication stay unchanged.
ALTER TABLE performance_review_versions DROP CONSTRAINT ck_performance_version_approval;
ALTER TABLE performance_review_versions ADD CONSTRAINT ck_performance_version_approval CHECK (
    (status NOT IN ('PENDING_APPROVAL','RETURNED_FOR_REVISION','APPROVED','LOCKED')
        OR num_nonnulls(reviewer_id, reviewer_comment, submit_decision_id) = 3)
    AND (status = 'CANCELLED' OR (status IN ('APPROVED','LOCKED')) = (approval_decision_id IS NOT NULL))
    AND (status <> 'RETURNED_FOR_REVISION' OR return_decision_id IS NOT NULL)
    AND (status NOT IN ('APPROVED','LOCKED') OR outcome = 'EXEMPT' OR final_kpi_score IS NOT NULL)
);

CREATE OR REPLACE FUNCTION protect_performance_review_version() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Performance review versions are historical records';
    END IF;
    IF TG_OP = 'INSERT' THEN
        IF NEW.status <> 'DRAFT' THEN
            RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Performance review version starts as a draft';
        END IF;
        RETURN NEW;
    END IF;
    IF OLD.status IN ('LOCKED','CANCELLED','RETURNED_FOR_REVISION') THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Preserve review history and create a new version for correction';
    END IF;
    IF ROW(NEW.id,NEW.review_id,NEW.version_no,NEW.employee_id,NEW.cycle_id,NEW.created_by_id,NEW.created_at,NEW.revision_reason)
        IS DISTINCT FROM ROW(OLD.id,OLD.review_id,OLD.version_no,OLD.employee_id,OLD.cycle_id,OLD.created_by_id,OLD.created_at,OLD.revision_reason) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Performance review identity cannot change';
    END IF;
    IF OLD.status IN ('APPROVED','PENDING_APPROVAL') AND
        (to_jsonb(NEW) - ARRAY['status','locked_at','locked_by_id','approval_decision_id','return_decision_id','cancellation_reason',
            'previous_version_no','locked','submit_action','approve_action','return_action','reroute_action'])
        IS DISTINCT FROM
        (to_jsonb(OLD) - ARRAY['status','locked_at','locked_by_id','approval_decision_id','return_decision_id','cancellation_reason',
            'previous_version_no','locked','submit_action','approve_action','return_action','reroute_action']) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Submitted review inputs cannot be rewritten';
    END IF;
    -- A cancellation retains the exact approval and all submitted inputs, even for native writers.
    IF OLD.status = 'APPROVED' AND NEW.status = 'CANCELLED' AND
        (to_jsonb(NEW) - ARRAY['status','cancellation_reason','previous_version_no','locked',
            'submit_action','approve_action','return_action','reroute_action'])
        IS DISTINCT FROM
        (to_jsonb(OLD) - ARRAY['status','cancellation_reason','previous_version_no','locked',
            'submit_action','approve_action','return_action','reroute_action']) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Cancellation must preserve the exact approved review and decision';
    END IF;
    IF (NEW.status = 'APPROVED' AND OLD.status NOT IN ('PENDING_APPROVAL','APPROVED'))
        OR (OLD.status = 'APPROVED' AND NEW.status NOT IN ('APPROVED','LOCKED','CANCELLED'))
        OR (OLD.status = 'PENDING_APPROVAL' AND NEW.status NOT IN ('PENDING_APPROVAL','APPROVED','RETURNED_FOR_REVISION','CANCELLED')) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Preserve submitted evidence and use the corresponding review decision';
    END IF;
    IF NEW.status = 'LOCKED' AND (
        OLD.status <> 'APPROVED' OR NOT EXISTS (
            SELECT FROM performance_review_decisions
            WHERE id = NEW.approval_decision_id AND review_version_id = NEW.id AND action = 'APPROVE' AND decided_at <= NEW.locked_at
        ) OR (NEW.outcome = 'SCORED' AND NOT EXISTS (
            SELECT FROM performance_review_results WHERE review_version_id = NEW.id
        ))
    ) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Lock requires the approved review and its scorecard evidence';
    END IF;
    RETURN NEW;
END $$;
