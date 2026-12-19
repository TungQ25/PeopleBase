-- A catalog label is presentation metadata. The V11 component and its consumers stay immutable.
CREATE TABLE pay_component_display_versions (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    component_code VARCHAR(30) NOT NULL REFERENCES pay_components(code),
    revision INTEGER NOT NULL CHECK (revision > 0),
    display_name VARCHAR(150) NOT NULL CHECK (btrim(display_name) <> ''),
    changed_by_id BIGINT NOT NULL REFERENCES user_accounts(id),
    changed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp() CHECK (isfinite(changed_at)),
    reason VARCHAR(2000) NOT NULL CHECK (btrim(reason) <> ''),
    UNIQUE (component_code, revision)
);

CREATE TRIGGER pay_component_display_immutable BEFORE UPDATE OR DELETE ON pay_component_display_versions
    FOR EACH ROW EXECUTE FUNCTION employee_history_immutable();
CREATE TRIGGER pay_component_display_no_truncate BEFORE TRUNCATE ON pay_component_display_versions
    FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable();
