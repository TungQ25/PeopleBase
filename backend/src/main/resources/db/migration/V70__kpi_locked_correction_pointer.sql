-- Owner approved 28/12/2026: retry an immutable returned/cancelled correction.
-- Keep the published LOCKED version until its fully reapproved correction is LOCKED.
CREATE OR REPLACE FUNCTION protect_performance_review_pointer() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE previous_status VARCHAR(24);
BEGIN
    IF TG_OP='INSERT' THEN
        IF NEW.current_version_no IS NOT NULL THEN
            RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='A new review must assemble its version before publication';
        END IF;
        RETURN NEW;
    END IF;
    IF ROW(NEW.id,NEW.employee_id,NEW.cycle_id,NEW.created_by_id,NEW.created_at)
        IS DISTINCT FROM ROW(OLD.id,OLD.employee_id,OLD.cycle_id,OLD.created_by_id,OLD.created_at) THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Review identity is immutable';
    END IF;
    IF NEW.current_version_no IS NOT DISTINCT FROM OLD.current_version_no THEN RETURN NEW; END IF;
    IF NEW.current_version_no IS NULL OR NEW.current_version_no<=COALESCE(OLD.current_version_no,0)
        OR (OLD.current_version_no IS NULL AND NEW.current_version_no<>1) THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Review pointer must advance from the first version';
    END IF;
    SELECT status INTO previous_status FROM performance_review_versions
        WHERE review_id=OLD.id AND version_no=OLD.current_version_no FOR SHARE;
    IF previous_status='LOCKED' THEN
        IF NOT EXISTS(SELECT FROM performance_review_versions WHERE review_id=NEW.id AND version_no=NEW.current_version_no AND locked FOR SHARE)
            OR EXISTS(SELECT FROM performance_review_versions WHERE review_id=NEW.id
                AND version_no>OLD.current_version_no AND version_no<NEW.current_version_no
                AND status NOT IN ('RETURNED_FOR_REVISION','CANCELLED') FOR SHARE) THEN
            RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Only a locked correction may supersede locked history; unfinished versions cannot be skipped';
        END IF;
    ELSIF NEW.current_version_no<>COALESCE(OLD.current_version_no,0)+1 THEN
        RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='An unlocked review pointer advances one version at a time';
    END IF;
    RETURN NEW;
END $$;
