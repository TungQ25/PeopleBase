-- Keep every stored revision pinned to approved Settings covering its full work day.
-- Freeze both sides before checking legacy rows; never repair or repoint history here.
LOCK TABLE organization_settings, scheduled_shifts IN ACCESS EXCLUSIVE MODE;

DO $$
DECLARE
    invalid_count BIGINT;
    invalid_sample TEXT;
BEGIN
    SELECT count(*) INTO invalid_count
    FROM scheduled_shifts s
    LEFT JOIN organization_settings o ON o.id = s.organization_settings_id
    WHERE o.id IS NULL OR o.approved_at IS NULL OR o.business_timezone <> s.business_timezone
        OR NOT daterange(o.effective_from, o.effective_to, '[)') @> s.work_day;
    IF invalid_count > 0 THEN
        SELECT string_agg(format('shift=%s settings=%s date=%s', id, organization_settings_id, work_date), '; ')
        INTO invalid_sample
        FROM (
            SELECT s.id, s.organization_settings_id, s.work_date
            FROM scheduled_shifts s
            LEFT JOIN organization_settings o ON o.id = s.organization_settings_id
            WHERE o.id IS NULL OR o.approved_at IS NULL OR o.business_timezone <> s.business_timezone
                OR NOT daterange(o.effective_from, o.effective_to, '[)') @> s.work_day
            ORDER BY s.id LIMIT 20
        ) invalid_rows;
        RAISE EXCEPTION USING ERRCODE = '23514',
            MESSAGE = format('ScheduledShift Settings coverage preflight failed: %s invalid rows', invalid_count),
            DETAIL = invalid_sample,
            HINT = 'Review source history with its owner; migration does not repair stored shifts.';
    END IF;
END $$;

ALTER TABLE organization_settings
    ADD COLUMN effective_period DATERANGE GENERATED ALWAYS AS (daterange(effective_from, effective_to, '[)')) STORED,
    ADD CONSTRAINT uk_settings_timezone_period UNIQUE (id, business_timezone, effective_period WITHOUT OVERLAPS);

-- BEFORE triggers cannot compare a generated value with the stored OLD value.
-- Ignore only that derived range, retaining every original input/approval/version rule.
CREATE OR REPLACE FUNCTION organization_settings_guard() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.approved_at IS NOT NULL THEN
            RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Approved settings revision cannot be deleted';
        END IF;
        RETURN OLD;
    END IF;
    IF TG_OP = 'UPDATE' AND OLD.approved_at IS NOT NULL THEN
        IF (to_jsonb(NEW) - 'effective_to' - 'version' - 'effective_period')
                IS DISTINCT FROM (to_jsonb(OLD) - 'effective_to' - 'version' - 'effective_period')
           OR (NEW.version IS DISTINCT FROM OLD.version AND NOT (OLD.effective_to IS NULL AND NEW.effective_to IS NOT NULL AND NEW.version = OLD.version + 1))
           OR (NEW.effective_to IS DISTINCT FROM OLD.effective_to
               AND NOT (OLD.effective_to IS NULL AND NEW.effective_to IS NOT NULL
                        AND NEW.effective_to > OLD.effective_from)) THEN
            RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Approved settings payload is immutable; create a new revision';
        END IF;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_catalog.pg_timezone_names WHERE name = NEW.business_timezone) THEN
        RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'Unknown explicit business timezone';
    END IF;
    RETURN NEW;
END $$;

-- Keep the original timezone FK and approval-at-insert trigger. Approved payloads
-- cannot lose approval; the temporal FK also protects parent closure at all isolations.
ALTER TABLE scheduled_shifts
    ADD CONSTRAINT fk_scheduled_shift_settings_period
    FOREIGN KEY (organization_settings_id, business_timezone, PERIOD work_day)
    REFERENCES organization_settings(id, business_timezone, PERIOD effective_period);
CREATE INDEX idx_scheduled_shift_settings_date ON scheduled_shifts(organization_settings_id, work_date);
