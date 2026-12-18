package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceReadDtos.Page;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.Normalizer;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AttendanceRequestQueue {
    private final JdbcTemplate jdbc;
    private final AuthorizationService auth;
    private final AttendanceDeviceFoundation devices;
    private final MissingAttendanceQueryService missing;
    private final EmployeeIdentityService calendar;
    private final Clock clock;

    public enum Kind { MISSING, DEVICE }
    public record Person(long id, String name, String code) {}
    public record Department(long id, String name) {}
    public record Row(long id, String reference, Person employee, Department department, LocalDate workDate,
                      String slot, String event, Instant proposedAt, Instant submittedAt, WorkflowRequestStatus status,
                      String intakeSource, Long logId, Long oldDeviceId, Long newDeviceId) {}
    public record Queue(String timezone, List<Department> departments, Page<Row> requests) {}

    public Queue list(Kind kind, String search, WorkflowRequestStatus status, Long departmentId,
                      LocalDate submittedDate, int page, int size, String username) {
        if (page < 0 || size < 1 || size > 100 || departmentId != null && departmentId < 1
                || search != null && search.length() > 150)
            throw new BusinessRuleException("Bộ lọc hoặc phân trang không hợp lệ.");
        var actor = auth.access(username).withoutSelfGrants();
        boolean device = kind == Kind.DEVICE;
        if (!actor.has(device ? AttendanceDeviceChangeService.APPROVE : AttendanceReadService.VIEW))
            throw AuthorizationService.denied();
        var zone = ZoneId.of(calendar.businessDateContext(clock).timezone());
        String data = device ? """
                select w.id,w.request_code,w.target_employee_id,w.submitted_at,w.status,r.business_date resource_date,
                    cast(null as text) slot,cast(null as text) event,cast(null as timestamptz) proposed_at,
                    cast(null as text) intake_source,cast(null as bigint) log_id,d.old_device_id,d.new_device_id
                from workflow_requests w join device_change_requests d on d.request_id=w.id
                join attendance_device_change_receipts r on r.request_id=w.id
                where w.submitted_at is not null
                """ : """
                select w.id,w.request_code,w.target_employee_id,w.submitted_at,w.status,s.work_date resource_date,
                    s.slot,m.event_type event,m.proposed_event_at proposed_at,m.intake_source,l.id log_id,
                    cast(null as bigint) old_device_id,cast(null as bigint) new_device_id
                from workflow_requests w join missing_attendance_requests m on m.request_id=w.id
                join scheduled_shifts s on s.id=m.scheduled_shift_id
                left join attendance_logs l on l.missing_request_id=w.id
                """;
        var rows = jdbc.query("""
                select r.*,e.first_name || ' ' || e.last_name employee_name,e.employee_code,d.id department_id,d.name department_name
                from (
                """ + data + """
                ) r join employees e on e.id=r.target_employee_id
                left join employee_assignments a on a.employee_id=e.id and a.effective_period @> r.resource_date
                left join departments d on d.id=a.department_id
                order by r.submitted_at desc nulls last,r.id desc
                """, (rs,n) -> row(rs,device));
        var choices = new TreeMap<Long,Department>();
        var filtered = new ArrayList<Row>();
        String term = normalize(search == null ? "" : search.strip());
        for (var row : rows) {
            LocalDate resourceDate = row.workDate();
            if (!visible(actor, row.employee().id(), resourceDate, device)) continue;
            if (row.department() != null) choices.putIfAbsent(row.department().id(),row.department());
            if (departmentId != null && (row.department() == null || row.department().id() != departmentId.longValue())) continue;
            if (status != null && row.status() != status) continue;
            if (submittedDate != null && (row.submittedAt() == null || !submittedDate.equals(row.submittedAt().atZone(zone).toLocalDate()))) continue;
            if (!term.isEmpty() && !normalize(row.employee().name()+" "+row.employee().code()+" "+row.reference()+" #"+row.id()).contains(term)) continue;
            filtered.add(row);
        }
        int from = (int) Math.min((long)page*size,filtered.size());
        int to = (int) Math.min((long)from+size,filtered.size());
        return new Queue(zone.getId(), List.copyOf(choices.values()),
                new Page<>(page,size,filtered.size(),filtered.subList(from,to)));
    }

    private boolean visible(Access actor, long employee, LocalDate date, boolean device) {
        if (device) return devices.canStaff(actor,employee,date,AttendanceDeviceChangeService.APPROVE,
                AttendanceDeviceChangeService.PROTECTED);
        return missing.canViewManagement(actor,employee,date);
    }

    private Row row(ResultSet rs, boolean device) throws SQLException {
        var department = rs.getObject("department_id",Long.class);
        var submitted = rs.getTimestamp("submitted_at");
        var proposed = rs.getTimestamp("proposed_at");
        return new Row(rs.getLong("id"),rs.getString("request_code"),
                new Person(rs.getLong("target_employee_id"),rs.getString("employee_name"),rs.getString("employee_code")),
                department == null ? null : new Department(department,rs.getString("department_name")),
                rs.getObject("resource_date",LocalDate.class),rs.getString("slot"),rs.getString("event"),
                proposed == null ? null : proposed.toInstant(),submitted == null ? null : submitted.toInstant(),
                WorkflowRequestStatus.valueOf(rs.getString("status")),rs.getString("intake_source"),rs.getObject("log_id",Long.class),
                device ? rs.getObject("old_device_id",Long.class) : null,device ? rs.getObject("new_device_id",Long.class) : null);
    }

    static String normalize(String text) {
        return Normalizer.normalize(text.toLowerCase(Locale.ROOT),Normalizer.Form.NFD)
                .replaceAll("\\p{M}","").replace('đ','d');
    }
}
