package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.MyAttendanceDtos.CheckinReadiness;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import jakarta.servlet.http.HttpServletRequest;

@Service
@RequiredArgsConstructor
public class AttendanceCheckinReadinessService {
    private final AttendanceDeviceFoundation foundation;
    private final AttendanceDeviceSecurity security;
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CheckinReadiness read(Long deviceId, String key, HttpServletRequest request, String username) {
        var actor = foundation.actor(username);
        foundation.self(actor, AttendanceSelfCheckinService.SELF);
        foundation.staff(actor, actor.employeeId(), actor.date(), AttendanceSelfCheckinService.SELF, AttendanceSelfCheckinService.PROTECTED);
        var blockers = new ArrayList<String>();
        if (!security.enabled() || !security.keyReady()) blockers.add("SERVICE_NOT_READY");
        var active = jdbc.queryForList("select id from registered_devices where employee_id=? and status='ACTIVE'",Long.class,actor.employeeId());
        Long id = active.size() == 1 ? active.getFirst() : null;
        if (id == null) blockers.add("NO_ACTIVE_DEVICE");
        if (deviceId == null || key == null || key.isBlank()) blockers.add("DEVICE_PROOF_MISSING");
        else {
            String hash = security.tokenHash(key);
            boolean valid = Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from registered_devices d join attendance_device_credentials c on c.device_id=d.id and c.employee_id=d.employee_id
                where d.id=? and d.employee_id=? and d.status='ACTIVE' and d.active_period @> clock_timestamp()
                and c.protocol='M04/1' and c.token_hash=?)
                """,Boolean.class,deviceId,actor.employeeId(),hash));
            if (!valid) blockers.add("DEVICE_NOT_AUTHORIZED");
        }
        String peer = security.peer(request);
        int count = jdbc.queryForObject("""
                select count(*) from allowed_company_networks n join attendance_network_decisions d on d.network_id=n.id
                join document_assets a on a.id=d.decision_asset_id and a.classification='ATTENDANCE_EVIDENCE' and a.byte_size>0
                and a.uploaded_by_id=d.actor_id and a.uploaded_at<=d.approved_at
                where n.effective_period @> clock_timestamp() and ?::inet <<= n.network
                """,Integer.class,peer);
        if (count != 1) blockers.add(count == 0 ? "NETWORK_NOT_ALLOWED" : "NETWORK_AMBIGUOUS");
        return new CheckinReadiness(blockers.isEmpty(), List.copyOf(blockers), id);
    }
}
