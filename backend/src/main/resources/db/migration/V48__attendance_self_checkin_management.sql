-- M04 capabilities only; no operational networks, keys, role or level grants.
INSERT INTO permissions(code,name,module,active) VALUES
 ('attendance.register_device','Đăng ký thiết bị chấm công của mình','attendance',true),
 ('attendance.view_device','Tra cứu thiết bị chấm công','attendance',true),
 ('attendance.view_device_protected','Tra cứu thiết bị của đối tượng được bảo vệ','attendance',true),
 ('attendance.manage_network','Quản lý mạng chấm công công ty','attendance',true),
 ('attendance.manage_device','Kích hoạt hoặc thu hồi thiết bị chấm công','attendance',true),
 ('attendance.manage_device_protected','Quản lý thiết bị của đối tượng được bảo vệ','attendance',true),
 ('attendance.create_device_change','Tạo yêu cầu đổi thiết bị của mình','attendance',true),
 ('attendance.approve_device_change','Duyệt yêu cầu đổi thiết bị chấm công','attendance',true),
 ('attendance.approve_device_change_protected','Duyệt đổi thiết bị của đối tượng được bảo vệ','attendance',true),
 ('attendance.self_checkin','Tự chấm công bằng thiết bị đã đăng ký','attendance',true);

ALTER TABLE registered_devices ADD COLUMN label varchar(120) CHECK(label IS NULL OR btrim(label)<>'');
CREATE TABLE attendance_device_credentials (
 device_id bigint PRIMARY KEY,
 employee_id bigint NOT NULL,
 token_hash varchar(64) NOT NULL UNIQUE CHECK(token_hash ~ '^[a-f0-9]{64}$'),
 protocol varchar(20) NOT NULL CHECK(protocol='M04/1'),
 FOREIGN KEY(device_id,employee_id) REFERENCES registered_devices(id,employee_id)
);
CREATE FUNCTION check_attendance_device_credential() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT FROM registered_devices d WHERE d.id=NEW.device_id AND d.employee_id=NEW.employee_id
     AND d.status='PENDING' AND d.device_key_hash='m04:v1:'||NEW.token_hash) THEN
  RAISE EXCEPTION USING ERRCODE='23514',MESSAGE='Device credential requires its exact pending registration';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER attendance_device_credential_valid BEFORE INSERT ON attendance_device_credentials
 FOR EACH ROW EXECUTE FUNCTION check_attendance_device_credential();
CREATE TABLE attendance_device_commands (
 request_key uuid PRIMARY KEY,
 actor_id bigint NOT NULL REFERENCES user_accounts(id),
 operation varchar(40) NOT NULL,
 payload jsonb NOT NULL CHECK(jsonb_typeof(payload)='object'),
 result jsonb NOT NULL CHECK(jsonb_typeof(result)='object'),
 recorded_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
DO $$ DECLARE t text; BEGIN
 FOREACH t IN ARRAY ARRAY['attendance_device_credentials','attendance_device_commands'] LOOP
  EXECUTE format('CREATE TRIGGER %I BEFORE UPDATE OR DELETE ON %I FOR EACH ROW EXECUTE FUNCTION employee_history_immutable()',t||'_history',t);
  EXECUTE format('CREATE TRIGGER %I BEFORE TRUNCATE ON %I FOR EACH STATEMENT EXECUTE FUNCTION employee_history_immutable()',t||'_no_truncate',t);
 END LOOP;
END $$;
