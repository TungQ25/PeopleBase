-- A seal can precede or even occur without a period lock. Never backfill a lock time from it.
ALTER TABLE payroll_periods
    ADD COLUMN first_input_locked_at TIMESTAMPTZ CHECK (isfinite(first_input_locked_at)),
    ADD COLUMN input_lock_history_unknown BOOLEAN NOT NULL DEFAULT TRUE;

-- V11 requires every lock to reference a sealed, immutable snapshot.
UPDATE payroll_periods p SET input_lock_history_unknown = FALSE
WHERE p.status = 'OPEN' AND NOT EXISTS (
    SELECT FROM payroll_source_snapshots s WHERE s.period_id = p.id AND s.sealed
);

ALTER TABLE payroll_periods ALTER COLUMN input_lock_history_unknown SET DEFAULT FALSE;

CREATE FUNCTION record_payroll_first_input_lock() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.first_input_locked_at IS NOT NULL OR NEW.input_lock_history_unknown THEN
            RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Input lock history is database managed';
        END IF;
        NEW.input_lock_history_unknown := NEW.status <> 'OPEN';
        RETURN NEW;
    END IF;
    IF NEW.first_input_locked_at IS DISTINCT FROM OLD.first_input_locked_at
        OR NEW.input_lock_history_unknown IS DISTINCT FROM OLD.input_lock_history_unknown THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Input lock history is immutable';
    END IF;
    IF OLD.first_input_locked_at IS NULL AND NOT OLD.input_lock_history_unknown
        AND OLD.status = 'OPEN' AND NEW.status <> 'OPEN' THEN
        IF NEW.status = 'INPUT_LOCKED' THEN
            NEW.first_input_locked_at := clock_timestamp();
        ELSE
            NEW.input_lock_history_unknown := TRUE;
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER payroll_first_input_lock BEFORE INSERT OR UPDATE ON payroll_periods
    FOR EACH ROW EXECUTE FUNCTION record_payroll_first_input_lock();
