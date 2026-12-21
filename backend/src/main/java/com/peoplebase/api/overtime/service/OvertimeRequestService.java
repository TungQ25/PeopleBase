package com.peoplebase.api.overtime.service;

import com.peoplebase.api.attendance.service.ScheduleAssignmentEmployeeLock;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.*;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Input;
import com.peoplebase.api.overtime.dto.OvertimeRequestDtos.*;
import com.peoplebase.api.overtime.enums.*;
import com.peoplebase.api.overtime.service.OvertimeRequestSources.*;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.ObjectMapper;

@Service
@Validated
@RequiredArgsConstructor
@Transactional(isolation=Isolation.READ_COMMITTED)
public class OvertimeRequestService {
    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final Clock clock;
    private final ObjectMapper json;
    private final AuthorizationService auth;
    private final UserAccountRepository accounts;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final EmployeeIdentityService calendar;
    private final OvertimeRequestSources sources;

    private record Action(long employee, Long id, String username, Access actor, UUID key, String operation, Input input) {}
    record Header(String code, String reason, OvertimeCompensationType type, long policy, long requester,
                          long version, String status) {}
    record Stored(long id, Source source) {}

    public List<EditorDay> personalEditorContext(List<LocalDate> dates, String username) {
        var actor = auth.access(username);
        var employee = actor.employeeId();
        if (employee==null || !auth.canSelf(actor,"overtime.create",employee)) throw AuthorizationService.denied();
        return editorContext(actor,employee,dates);
    }

    public List<EditorDay> delegatedEditorContext(long employee,List<LocalDate> dates,String username) {
        var actor = auth.access(username).withoutSelfGrants();
        if (Objects.equals(employee,actor.employeeId()) || !actor.has("overtime.create_for_others"))
            throw AuthorizationService.denied();
        return editorContext(actor,employee,dates);
    }

    private List<EditorDay> editorContext(Access actor,long employee,List<LocalDate> dates) {
        check(actor,employee,actor.date());
        if (dates.isEmpty()) throw new BusinessRuleException("Cần chọn ngày làm thêm.");
        var distinct = dates.stream().distinct().sorted().toList();
        distinct.forEach(date -> check(actor,employee,date));
        return sources.editorDays(employee,distinct,calendar.lockBusinessDate(clock));
    }

    public RequestView save(Long employee, Long id, @NotNull @Valid Draft draft, String username) {
        if ((id==null)!=(draft.expectedVersion()==null))
            throw new BusinessRuleException("Chỉ khi sửa đơn mới phải gửi phiên bản.");
        var a = begin(employee,id,username,draft.requestKey(),id==null ? "CREATE" : "EDIT",draft);
        var prior = replay(a);
        if (prior!=null) return prior;
        if (id!=null) {
            lockDraft(a,draft.expectedVersion());
            authorizeStored(a);
        }
        var now = calendar.lockBusinessDate(clock);
        authorize(a.actor(),employee,draft.details());
        var resolved = sources.resolve(employee,id,draft.compensationType(),draft.details(),now,false);
        var policy = resolved.policy();
        long actor = a.actor().accountId();
        if (id==null) {
            id = jdbc.queryForObject("""
                    insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason,updated_by_id)
                    values (?,'OVERTIME',?,?,?,?) returning id
                    """,Long.class,"OT-"+UUID.randomUUID(),actor,employee,draft.reason().trim(),actor);
            jdbc.update("""
                    insert into overtime_requests(request_id,employee_id,policy_id,max_details,compensation_type)
                    values (?,?,?,?,?)
                    """,id,employee,policy.id(),policy.maxDetails(),draft.compensationType().name());
        } else {
            jdbc.update("delete from overtime_request_details where request_id=?",id);
            jdbc.update("""
                    update overtime_requests set policy_id=?,max_details=?,compensation_type=? where request_id=?
                    """,policy.id(),policy.maxDetails(),draft.compensationType().name(),id);
            jdbc.update("""
                    update workflow_requests set reason=?,updated_at=current_timestamp,updated_by_id=? where id=?
                    """,draft.reason().trim(),actor,id);
        }
        int number = 0;
        for (var s : resolved.lines()) {
            var d = s.detail();
            jdbc.update("""
                    insert into overtime_request_details(request_id,employee_id,work_date,detail_no,policy_id,max_details,
                        compensation_type,compensatory_policy_id,schedule_assignment_id,schedule_id,day_context,
                        holiday_calendar_day_id,window_id,window_start,window_end,settings_id,business_timezone,
                        requested_start,requested_end)
                    values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """,id,employee,d.workDate(),++number,policy.id(),policy.maxDetails(),draft.compensationType().name(),
                    s.conversion(),s.assignment(),s.schedule(),s.context().name(),s.holiday(),s.window(),s.windowStart(),
                    s.windowEnd(),s.settings(),s.timezone(),d.startTime(),d.endTime());
        }
        return finish(a,id,now,resolved.warnings());
    }

    public RequestView submit(Long employee, Long id, @NotNull @Valid Submit input, String username) {
        var a = begin(employee,id,username,input.requestKey(),"SUBMIT",input);
        var prior = replay(a);
        if (prior!=null) return prior;
        var header = lockDraft(a,input.expectedVersion());
        var saved = read(id).stream().map(Stored::source).toList();
        var details = saved.stream().map(Source::detail).toList();
        if (details.isEmpty()) throw new ConflictException("Đơn chưa có chi tiết.");
        authorize(a.actor(),employee,details);
        var now = calendar.lockBusinessDate(clock);
        var fresh = sources.resolve(employee,id,header.type(),details,now,true);
        if (fresh.policy().id()!=header.policy() || !saved.equals(fresh.lines()))
            throw new ConflictException("Nguồn lịch hoặc chính sách đã thay đổi. Cần cập nhật bản nháp.");
        long permission = jdbc.queryForList("select id from permissions where code='overtime.approve' and active for share",
                Long.class).stream().findFirst().orElseThrow(() -> new ConflictException("Thiếu quyền duyệt OT đang hoạt động."));
        var route = new RoutingSnapshot(1,List.of(new ApprovalStep(1,"OT",permission,null,"PERMISSION_QUEUE")),
                false,null,null,null,null,"OVERTIME");
        int queued = jdbc.update("""
                insert into approval_tasks(request_id,step_no,step_code,required_permission_id,routing_business_date,status)
                values (?,1,'OT',?,?,'PENDING')
                on conflict(request_id,step_no) do update set status='PENDING',
                    required_permission_id=excluded.required_permission_id,routing_business_date=excluded.routing_business_date,
                    assigned_to_id=null,assigned_at=null,completed_at=null,updated_at=current_timestamp,
                    updated_by_id=?,version=approval_tasks.version+1
                where approval_tasks.status='CANCELLED' and approval_tasks.step_code='OT'
                  and exists(select from overtime_workflow_commands c where c.request_id=excluded.request_id
                    and c.operation='WITHDRAW')
                  and not exists(select from approval_decisions d where d.request_id=excluded.request_id)
                """,id,permission,now.date(),a.actor().accountId());
        if (queued!=1) throw new ConflictException("Bước duyệt OT đã thay đổi.");
        jdbc.update("""
                update workflow_requests set status='PENDING',submitted_at=?,routing_snapshot=cast(? as jsonb),
                    current_step_no=1,updated_at=current_timestamp,updated_by_id=?,version=version+1 where id=?
                """,Timestamp.from(now.checkedAt()),json.writeValueAsString(route),a.actor().accountId(),id);
        return finish(a,id,now,fresh.warnings());
    }

    private Action begin(Long employee, Long id, String username, UUID key, String operation, Input input) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var actor = auth.access(username);
        accounts.lockById(actor.accountId()).orElseThrow(AuthorizationService::denied);
        check(actor,employee,actor.date());
        employeeLock.lock(employee);
        var fresh = auth.access(username);
        if (!actor.accountId().equals(fresh.accountId())) throw AuthorizationService.denied();
        check(fresh,employee,fresh.date());
        return new Action(employee,id,username,fresh,key,operation,input);
    }

    private void check(Access actor, Long employee, LocalDate date) {
        String permission = employee.equals(actor.employeeId()) ? "overtime.create" : "overtime.create_for_others";
        if (!auth.canEmployee(actor,permission,"overtime.request_protected",employee,date))
            throw AuthorizationService.denied();
    }

    private void authorize(Access actor, Long employee, List<Detail> details) {
        details.stream().map(Detail::workDate).distinct().forEach(d -> check(actor,employee,d));
    }

    private void authorizeStored(Action a) {
        authorize(a.actor(),a.employee(),read(a.id()).stream().map(s -> s.source().detail()).toList());
    }

    private RequestView replay(Action a) {
        return jdbc.query("""
                select c.result,c.actor_id=? and c.operation=? and c.payload=cast(? as jsonb)
                    and c.request_id=coalesce(cast(? as bigint),c.request_id) and o.employee_id=?
                from overtime_request_commands c join overtime_requests o using(request_id) where c.request_key=?
                """,(r,n) -> {
            if (!r.getBoolean(2)) throw new ConflictException("Mã lệnh đã được sử dụng.");
            var view = json.readValue(r.getString(1),RequestView.class);
            authorize(a.actor(),a.employee(),view.details().stream().map(Line::requested).toList());
            return view;
        },a.actor().accountId(),a.operation(),json.writeValueAsString(a.input()),a.id(),a.employee(),a.key())
                .stream().findFirst().orElse(null);
    }

    Header header(long id, long employee) {
        return jdbc.query("""
                select w.request_code,w.reason,o.compensation_type,o.policy_id,w.requester_id,w.version,w.status
                from workflow_requests w join overtime_requests o on o.request_id=w.id
                where w.id=? and o.employee_id=? for update of w
                """,(r,n) -> new Header(r.getString(1),r.getString(2),OvertimeCompensationType.valueOf(r.getString(3)),
                r.getLong(4),r.getLong(5),r.getLong(6),r.getString(7)),id,employee).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn OT."));
    }

    private Header lockDraft(Action a,long version) {
        var h = header(a.id(),a.employee());
        if (h.requester()!=a.actor().accountId() && !Objects.equals(a.employee(),a.actor().employeeId()))
            throw AuthorizationService.denied();
        if (!"DRAFT".equals(h.status()) || h.version()!=version) throw new ConflictException("Đơn đã gửi hoặc đã thay đổi.");
        return h;
    }

    List<Stored> read(long id) {
        return jdbc.query("""
                select * from overtime_request_details where request_id=? order by detail_no
                """,(r,n) -> new Stored(r.getLong("id"),new Source(
                new Detail(r.getObject("work_date",LocalDate.class),r.getObject("requested_start",LocalTime.class),
                        r.getObject("requested_end",LocalTime.class)),r.getLong("schedule_assignment_id"),
                r.getLong("schedule_id"),OvertimeDayContext.valueOf(r.getString("day_context")),
                r.getObject("holiday_calendar_day_id",Long.class),r.getLong("settings_id"),
                r.getString("business_timezone"),r.getLong("window_id"),r.getObject("window_start",LocalTime.class),
                r.getObject("window_end",LocalTime.class),r.getObject("compensatory_policy_id",Long.class))),id);
    }

    private RequestView finish(Action a,long id,BusinessDateContext now,List<String> warnings) {
        var header = header(id,a.employee());
        var rows = read(id);
        var current = calendar.lockBusinessDate(clock);
        var actor = auth.access(a.username());
        if (!actor.accountId().equals(a.actor().accountId())) throw AuthorizationService.denied();
        if (!now.date().equals(current.date()) || !now.settingsId().equals(current.settingsId()))
            throw new ConflictException("Ngày nghiệp vụ đã thay đổi.");
        authorize(actor,a.employee(),rows.stream().map(s -> s.source().detail()).toList());
        var lines = new ArrayList<Line>();
        for (var row : rows) {
            var s = row.source();
            lines.add(new Line(row.id(),lines.size()+1,s.detail(),s.context(),s.schedule(),s.window()));
        }
        var result = new RequestView(id,header.code(),a.employee(),header.version(),
                "PENDING".equals(header.status()) ? "PENDING_APPROVAL" : header.status(),
                header.policy(),header.type(),header.reason(),lines,warnings);
        jdbc.update("""
                insert into overtime_request_commands(request_key,actor_id,request_id,operation,payload,result)
                values (?,?,?,?,cast(? as jsonb),cast(? as jsonb))
                """,a.key(),actor.accountId(),id,a.operation(),json.writeValueAsString(a.input()),json.writeValueAsString(result));
        var log = new AuditLog();
        log.setActor(accounts.getReferenceById(actor.accountId()));
        log.setActorUsername(a.username());
        log.setReason(header.reason());
        log.setEntityType("OvertimeRequest");
        log.setEntityId(id);
        log.setAction("OVERTIME_REQUEST_"+a.operation());
        log.setOccurredAt(LocalDateTime.ofInstant(current.checkedAt(),ZoneOffset.UTC));
        log.setAfterData(new AuditData(1,Map.of("requestKey",a.key().toString(),"status",result.status(),
                "version",Long.toString(header.version()),"employeeId",Long.toString(a.employee()),
                "policyId",Long.toString(header.policy()),"compensationType",header.type().name(),
                "settingsId",now.settingsId().toString())));
        em.persist(log);
        em.flush();
        return result;
    }
}
