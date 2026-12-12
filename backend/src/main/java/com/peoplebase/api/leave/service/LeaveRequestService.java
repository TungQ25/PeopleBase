package com.peoplebase.api.leave.service;

import com.peoplebase.api.attendance.service.ScheduleAssignmentEmployeeLock;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.*;
import com.peoplebase.api.leave.entity.*;
import com.peoplebase.api.leave.service.LeaveRequestSources.Slot;
import jakarta.persistence.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.ObjectMapper;

@Service
@Transactional
@Validated
@RequiredArgsConstructor
public class LeaveRequestService {
    private final LeaveRequestSources sources;
    private final LeaveSubmissionRouting routing;
    private final LeaveReservationService reservations;
    private final CompensatoryLeaveService compensatory;
    private final AuthorizationService auth;
    private final UserAccountRepository accounts;
    private final ScheduleAssignmentEmployeeLock employees;
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    private record Action(String name, UUID key, Long employee, Long request, String username, Long actor, Input input) {}
    private record Header(String code, Type type, String reason, long version) {}

    public RequestView save(Long employee, Long id, @NotNull @Valid Draft draft, String username) {
        if ((id==null)!=(draft.expectedVersion()==null))
            throw new BusinessRuleException("Chỉ khi sửa đơn mới phải gửi phiên bản hiện tại.");
        var action = begin(employee,id,username,id==null ? "CREATE" : "EDIT",draft.requestKey(),draft);
        var prior = replay(action);
        if (prior!=null) return prior;
        Header old = id==null ? null : lockDraft(action,draft.expectedVersion());
        if (old!=null) authorizeDates(action,stored(id).stream().map(Slot::detail).toList());
        var time = active(draft.leaveType());
        var warnings = new LinkedHashSet<String>();
        sources.window(draft.details(),time);
        var details = sources.expand(draft.details());
        var slots = sources.resolve(employee,auth.access(username),time,details,warnings);
        var reason = draft.reason().trim();
        String code = old==null ? "LV-"+draft.requestKey() : old.code();
        if (id==null) {
            id = jdbc.queryForObject("""
                    insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason,updated_by_id)
                    values (?,'LEAVE',?,?,?,?) returning id
                    """,Long.class,code,action.actor(),employee,reason,action.actor());
            jdbc.update("insert into leave_requests(request_id,employee_id,leave_type_code) values (?,?,?)",
                    id,employee,draft.leaveType().name());
        } else {
            jdbc.update("delete from leave_request_days where request_id=?",id);
            jdbc.update("update leave_requests set leave_type_code=? where request_id=?",draft.leaveType().name(),id);
            jdbc.update("update workflow_requests set reason=?,updated_by_id=?,updated_at=current_timestamp,version=version+1 where id=?",
                    reason,action.actor(),id);
        }
        for (var slot : slots) {
            jdbc.update("""
                    insert into leave_request_days(request_id,employee_id,work_date,slot,scheduled_shift_id)
                    values (?,?,?,?,?)
                    """,id,employee,slot.detail().date(),slot.detail().unit().name(),slot.shiftId());
        }
        return finish(action,id,code,draft.leaveType(),reason,"DRAFT",slots,time,warnings);
    }

    public RequestView submit(Long employee, Long id, @NotNull @Valid Submit request, String username) {
        var action = begin(employee,id,username,"SUBMIT",request.requestKey(),request);
        var prior = replay(action);
        if (prior!=null) return prior;
        var header = lockDraft(action,request.expectedVersion());
        var time = active(header.type());
        var pinned = stored(id);
        if (pinned.isEmpty()) throw new ConflictException("Đơn thiếu chi tiết.");
        var details = pinned.stream().map(Slot::detail).toList();
        sources.window(details,time);
        var warnings = new LinkedHashSet<String>();
        var slots = sources.resolve(employee,auth.access(username),time,details,warnings);
        if (!slots.equals(pinned)) throw new ConflictException("Nguồn lịch đã thay đổi. Cần cập nhật đơn nháp.");
        if (header.type()==Type.COMPENSATORY_LEAVE)
            compensatory.reserve(id,employee,action.actor(),header.reason());
        var policy = header.type()==Type.ANNUAL_LEAVE
                ? reservations.reserve(id,employee,action.actor(),time.date(),slots,header.reason()) : null;
        jdbc.update("""
                update leave_requests set registration_settings_id=?, registration_timezone=?,
                    policy_assignment_id=?,policy_id=?,policy_basis_date=? where request_id=?
                """,time.settingsId(),time.timezone(),policy==null ? null : policy.getId(),
                policy==null ? null : policy.getPolicyId(),policy==null ? null : time.date(),id);
        var path = routing.prepare(id,employee,action.actor(),time,warnings);
        var checked = recheck(action,time,details);
        jdbc.update("""
                update workflow_requests set status='PENDING',current_step_no=1,submitted_at=?,routing_snapshot=cast(? as jsonb),
                    updated_by_id=?,updated_at=current_timestamp,version=version+1 where id=?
                """,java.sql.Timestamp.from(checked.checkedAt()),json.writeValueAsString(path),action.actor(),id);
        String state = "HR".equals(path.steps().getFirst().stepCode()) ? "PENDING_HR_APPROVAL" : "PENDING_MANAGER_APPROVAL";
        return finish(action,id,header.code(),header.type(),header.reason(),state,slots,time,warnings);
    }

    private Action begin(Long employee, Long id, String username, String name, UUID key, Input input) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var actor = auth.access(username);
        sources.authorize(actor,employee,actor.date());
        accounts.lockById(actor.accountId()).orElseThrow(AuthorizationService::denied);
        employees.lock(employee);
        return new Action(name,key,employee,id,username,actor.accountId(),input);
    }

    private BusinessDateContext active(Type code) {
        var type = em.find(LeaveType.class,code.name(),LockModeType.PESSIMISTIC_READ);
        if (type==null || type.getStatus()!=LeaveType.Status.ACTIVE)
            throw new ConflictException("Loại nghỉ không còn hoạt động.");
        return calendar.lockBusinessDate(clock);
    }

    private Header lockDraft(Action action, long version) {
        var header = jdbc.query("""
                select w.request_code,r.leave_type_code,w.reason,w.version,w.status,w.requester_id
                from workflow_requests w join leave_requests r on r.request_id=w.id
                where w.id=? and r.employee_id=? and w.request_type='LEAVE' for update of w,r
                """,(rs,n) -> {
            if (rs.getLong(6)!=action.actor()) throw AuthorizationService.denied();
            if (!"DRAFT".equals(rs.getString(5)) || rs.getLong(4)!=version)
                throw new ConflictException("Đơn đã thay đổi hoặc không còn là bản nháp.");
            return new Header(rs.getString(1),Type.valueOf(rs.getString(2)),rs.getString(3),rs.getLong(4));
        },action.request(),action.employee());
        return header.stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn nghỉ."));
    }

    List<Slot> stored(Long id) {
        return jdbc.query("""
                select work_date,slot,scheduled_shift_id from leave_request_days where request_id=?
                order by work_date,case slot when 'MORNING_SHIFT' then 1 else 2 end
                """,(rs,n) -> new Slot(new Detail(rs.getObject(1,LocalDate.class),Unit.valueOf(rs.getString(2))),
                rs.getLong(3)),id);
    }

    private RequestView replay(Action a) {
        return jdbc.query("""
                select request_id,result,actor_id=? and operation=? and payload=cast(? as jsonb) as matches
                from leave_request_commands where request_key=?
                """,(rs,n) -> {
            if (!rs.getBoolean(3) || a.request()!=null && a.request()!=rs.getLong(1))
                throw new ConflictException("Mã lệnh đã dùng cho yêu cầu khác.");
            var view = json.readValue(rs.getString(2),RequestView.class);
            if (view.employeeId()!=a.employee()) throw new ConflictException("Mã lệnh đã sử dụng.");
            authorizeDates(a,view.details());
            return view;
        },a.actor(),a.name(),json.writeValueAsString(a.input()),a.key()).stream().findFirst().orElse(null);
    }

    private void authorizeDates(Action a, List<Detail> details) {
        var actor = auth.access(a.username());
        if (!a.actor().equals(actor.accountId())) throw AuthorizationService.denied();
        details.stream().map(Detail::date).distinct().forEach(d -> sources.authorize(actor,a.employee(),d));
    }

    private BusinessDateContext recheck(Action a, BusinessDateContext time, List<Detail> details) {
        authorizeDates(a,details);
        var now = calendar.lockBusinessDate(clock);
        if (!time.settingsId().equals(now.settingsId()) || !time.date().equals(now.date()))
            throw new ConflictException("Ngày nghiệp vụ hoặc cấu hình đã thay đổi.");
        sources.window(details,now);
        return now;
    }

    private RequestView finish(Action a, Long id, String code, Type type, String reason, String status,
                               List<Slot> slots, BusinessDateContext time, Set<String> warnings) {
        var details = slots.stream().map(Slot::detail).toList();
        long version = jdbc.queryForObject("select version from workflow_requests where id=?",Long.class,id);
        var view = new RequestView(id,code,a.employee(),type,reason,status,version,details,
                BigDecimal.valueOf(slots.size()).divide(BigDecimal.TWO),List.copyOf(warnings));
        jdbc.update("""
                insert into leave_request_commands(request_key,actor_id,request_id,operation,payload,result)
                values (?,?,?,?,cast(? as jsonb),cast(? as jsonb))
                """,a.key(),a.actor(),id,a.name(),json.writeValueAsString(a.input()),json.writeValueAsString(view));
        var now = recheck(a,time,details);
        var audit = new AuditLog();
        audit.setActor(accounts.getReferenceById(a.actor()));
        audit.setActorUsername(a.username());
        audit.setAction("LEAVE_REQUEST_"+a.name());
        audit.setEntityType("LeaveRequest");
        audit.setEntityId(id);
        audit.setReason(reason);
        audit.setOccurredAt(LocalDateTime.ofInstant(now.checkedAt(),ZoneOffset.UTC));
        audit.setAfterData(new AuditData(1,Map.of("employeeId",a.employee().toString(),"command",a.key().toString(),
                "version",Long.toString(version),"status",status,"settingsId",now.settingsId().toString(),
                "requestedDays",view.requestedDays().toString(),"shiftIds",slots.stream().map(Slot::shiftId).toList().toString())));
        em.persist(audit);
        em.flush();
        return view;
    }
}
