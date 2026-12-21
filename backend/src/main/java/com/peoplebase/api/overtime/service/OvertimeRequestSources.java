package com.peoplebase.api.overtime.service;

import com.peoplebase.api.attendance.repository.AssignmentSourceRepository;
import com.peoplebase.api.attendance.service.AttendanceCycleScheduleLock;
import com.peoplebase.api.attendance.service.WorkCalendarDateLock;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.service.EmployeeAssignmentService;
import com.peoplebase.api.overtime.dto.OvertimePolicyDtos.*;
import com.peoplebase.api.overtime.dto.OvertimeRequestDtos.*;
import com.peoplebase.api.overtime.enums.*;
import com.peoplebase.api.overtime.repository.OvertimePolicyStore;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import static com.peoplebase.api.overtime.enums.OvertimeDayContext.*;

@Component
@RequiredArgsConstructor
class OvertimeRequestSources {
    static final class Ineligible extends ConflictException {
        Ineligible(String reason) { super(reason); }
    }
    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final Clock clock;
    private final EmployeeIdentityService calendar;
    private final WorkCalendarDateLock dates;
    private final AttendanceCycleScheduleLock schedules;
    private final AssignmentSourceRepository lifecycle;
    private final EmployeeAssignmentService organization;
    private final OvertimePolicyStore policies;
    private final OvertimeRequestLimits limits;

    record Source(Detail detail, long assignment, long schedule, OvertimeDayContext context, Long holiday,
                  long settings, String timezone, long window, LocalTime windowStart, LocalTime windowEnd,
                  Long conversion) {}
    record Resolved(Policy policy, List<Source> lines, List<String> warnings) {}
    private record Assignment(long id, long schedule) {}
    private record Day(Assignment assignment, OvertimeDayContext context, Long holiday, long settings,
                       String timezone, List<Hours> shifts) {}
    private record Hours(LocalTime start, LocalTime end) {}

    Resolved resolve(Long employee, Long request, OvertimeCompensationType type, List<Detail> details,
                     BusinessDateContext now, boolean submitting) {
        return resolve(employee,request,type,details,now,submitting,false);
    }

    Resolved review(Long employee, Long request, OvertimeCompensationType type, List<Detail> details,
                    BusinessDateContext now) {
        return resolve(employee,request,type,details,now,true,true);
    }

    Resolved reviewCompensation(Long employee, Long request, OvertimeCompensationType type, List<Detail> details,
                               BusinessDateContext now) {
        return resolve(employee,request,type,details,now,true,true,true);
    }

    private Resolved resolve(Long employee, Long request, OvertimeCompensationType type, List<Detail> details,
                             BusinessDateContext now, boolean submitting, boolean reviewing) {
        return resolve(employee,request,type,details,now,submitting,reviewing,false);
    }

    private Resolved resolve(Long employee, Long request, OvertimeCompensationType type, List<Detail> details,
                             BusinessDateContext now, boolean submitting, boolean reviewing, boolean historical) {
        for (var d : details) {
            if (!d.startTime().isBefore(d.endTime())
                    || d.startTime().getNano()%1000!=0 || d.endTime().getNano()%1000!=0)
                throw new BusinessRuleException("Khoảng OT phải cùng ngày và có độ chính xác tối đa micro giây.");
        }
        var days = eligibleDays(employee,details.stream().map(Detail::workDate).toList(),now,historical);
        var warnings = new LinkedHashSet<String>();
        var lines = new ArrayList<Source>();
        var ends = new HashMap<LocalDate,LocalTime>();
        for (var detail : details.stream().sorted(Comparator.comparing(Detail::workDate)
                .thenComparing(Detail::startTime)).toList()) {
            var previous = ends.put(detail.workDate(),detail.endTime());
            if (previous!=null && detail.startTime().isBefore(previous))
                throw new BusinessRuleException("Các chi tiết trong cùng đơn không được giao nhau.");
        }
        Policy policy = null;
        for (var d : details) {
            var day = days.get(d.workDate());
            var a = day.assignment();
            var policyId = policyId(d.workDate(),day,now);
            if (policy!=null && policy.id()!=policyId) throw policyConflict();
            if (policy==null) policy = policies.find(policyId);
            if (details.size()>policy.maxDetails() || (!reviewing && d.workDate().isBefore(now.date().minusDays(policy.backdateDays())))
                    || policy.minDetailMinutes()!=null && Duration.between(d.startTime(),d.endTime()).toMinutes()<policy.minDetailMinutes())
                throw new BusinessRuleException("Vượt số chi tiết, thời hạn hồi tố hoặc chưa đủ thời lượng OT.");
            var selected = windows(policy,day).filter(v -> {
                var w = v.window();
                return w.compensationType()==type
                        && !d.startTime().isBefore(w.startTime()) && !d.endTime().isAfter(w.endTime());
            }).findFirst().orElseThrow(() -> new BusinessRuleException("Chi tiết phải nằm trọn một khung OT đúng hình thức hưởng."));
            if (day.context()==NORMAL_WORKING_DAY && day.shifts().stream().anyMatch(h ->
                    d.startTime().isBefore(h.end()) && d.endTime().isAfter(h.start())))
                throw new BusinessRuleException("Giờ OT trùng ca làm việc bình thường.");
            var source = new Source(d,a.id(),a.schedule(),day.context(),day.holiday(),day.settings(),day.timezone(),
                    selected.id(),selected.window().startTime(),selected.window().endTime(),selected.compensatoryPolicyId());
            if (!conversionAvailable(source.conversion(),d.workDate(),now))
                throw new Ineligible("Thiếu căn cứ quy đổi nghỉ bù tại ngày OT.");
            conflicts(employee,request,source,submitting,warnings);
            lines.add(source);
        }
        if (submitting) limits.validate(employee,request,lines,policy.limits());
        return new Resolved(policy,lines,List.copyOf(warnings));
    }

    List<EditorDay> editorDays(long employee, List<LocalDate> workDates, BusinessDateContext now) {
        var days = eligibleDays(employee,workDates,now,false);
        var versions = new HashMap<Long,Policy>();
        return days.entrySet().stream().map(entry -> {
            var date = entry.getKey();
            var day = entry.getValue();
            var policy = versions.computeIfAbsent(policyId(date,day,now),policies::find);
            var windows = windows(policy,day).filter(w -> conversionAvailable(w.compensatoryPolicyId(),date,now))
                    .map(WindowView::window).map(w -> new EditorWindow(w.compensationType(),w.startTime(),w.endTime())).toList();
            return new EditorDay(date,day.context(),policy.id(),policy.maxDetails(),now.date().minusDays(policy.backdateDays()),
                    policy.minDetailMinutes(),windows);
        }).toList();
    }

    private Map<LocalDate,Day> eligibleDays(long employee, List<LocalDate> workDates, BusinessDateContext now, boolean historical) {
        var target = em.find(Employee.class,employee);
        em.refresh(target);
        if (!historical && target.getStatus()!=EmployeeStatus.ACTIVE || target.getActualJoinDate()==null
                || target.getActualJoinDate().isAfter(now.date()) || target.getOnboardingClosedAt()!=null
                || "CONTRACTOR".equals(target.getEmployeeType().getCode()))
            throw new Ineligible("Nhân viên chưa đủ điều kiện đăng ký làm thêm.");
        if (!historical) placement(employee,now.date());
        var last = lifecycle.approvedLastWorkingDates(employee);
        var assignments = new TreeMap<LocalDate,Assignment>();
        for (var date : workDates) {
            if (date.getYear()<1 || date.getYear()>9999)
                throw new BusinessRuleException("Ngày làm thêm không hợp lệ.");
            assignments.computeIfAbsent(date,day -> assignment(employee,day));
        }
        schedules.lockAll(assignments.values().stream().map(Assignment::schedule).toList());
        var days = new TreeMap<LocalDate,Day>();
        for (var date : assignments.keySet()) {
            dates.lock(date);
            if (date.isBefore(target.getActualJoinDate()) || last.size()>1
                    || target.getTerminationDate()!=null && date.isAfter(target.getTerminationDate())
                    || historical && target.getStatus()==EmployeeStatus.RESIGNED && last.isEmpty()
                    || last.stream().anyMatch(x -> x.getLastWorkingDate()==null || date.isAfter(x.getLastWorkingDate()))
                    || lifecycle.hasUnpublishedPlan(employee,date))
                throw new Ineligible("Ngày OT nằm ngoài thời gian làm việc hợp lệ hoặc còn biến động nhân sự.");
            placement(employee,date);
            days.put(date,day(employee,date,assignments.get(date)));
        }
        return days;
    }

    private long policyId(LocalDate date, Day day, BusinessDateContext now) {
        var matches = jdbc.queryForList("""
                select distinct p.id from overtime_windows w join overtime_policies p on p.id=w.policy_id
                where w.schedule_id=? and w.day_context=? and p.effective_period @> cast(? as date)
                  and p.approved_at<=?
                """,Long.class,day.assignment().schedule(),day.context().name(),date,java.sql.Timestamp.from(now.checkedAt()));
        if (matches.size()!=1) throw policyConflict();
        return matches.getFirst();
    }

    private ConflictException policyConflict() {
        return new ConflictException("Mọi chi tiết phải thuộc cùng một phiên bản chính sách OT hợp lệ.");
    }

    private java.util.stream.Stream<WindowView> windows(Policy policy, Day day) {
        return policy.windows().stream().filter(w -> w.window().scheduleId()==day.assignment().schedule()
                && w.window().dayContext()==day.context());
    }

    private boolean conversionAvailable(Long conversion, LocalDate date, BusinessDateContext now) {
        return conversion==null || !jdbc.queryForList("""
                select id from compensatory_policies where id=? and effective_period @> cast(? as date)
                    and approved_at<=? for share
                """,Long.class,conversion,date,java.sql.Timestamp.from(now.checkedAt())).isEmpty();
    }

    // Recheck the day worked, not the employee's status on the later HR review date.
    void requireWorkedDay(long employee, LocalDate date) {
        var target = em.find(Employee.class,employee);
        em.refresh(target);
        var last = lifecycle.approvedLastWorkingDates(employee);
        if (target.getActualJoinDate()==null || date.isBefore(target.getActualJoinDate())
                || target.getOnboardingClosedAt()!=null || "CONTRACTOR".equals(target.getEmployeeType().getCode())
                || target.getTerminationDate()!=null && date.isAfter(target.getTerminationDate())
                || last.size()>1 || last.stream().anyMatch(x -> x.getLastWorkingDate()==null
                    || date.isAfter(x.getLastWorkingDate())) || lifecycle.hasUnpublishedPlan(employee,date))
            throw new Ineligible("Ngày OT không đủ điều kiện xác nhận giờ làm thực tế.");
        placement(employee,date);
        var assigned = assignment(employee,date);
        schedules.lockAll(List.of(assigned.schedule()));
        dates.lock(date);
        day(employee,date,assigned);
    }

    private void placement(long employee, LocalDate date) {
        var placement = organization.effectiveAssignment(employee,date);
        if (placement==null || placement.getManagementLevel()==ManagementLevel.CEO)
            throw new Ineligible("Thiếu phân công hợp lệ hoặc nhân viên là CEO.");
    }

    private Assignment assignment(long employee, LocalDate date) {
        return jdbc.query("""
                select id,schedule_id from employee_schedule_assignments where employee_id=?
                    and effective_period @> cast(? as date) for share
                """,(r,n) -> new Assignment(r.getLong(1),r.getLong(2)),employee,date).stream().findFirst()
                .orElseThrow(() -> new ConflictException("Thiếu lịch làm việc tại ngày OT."));
    }

    private Day day(long employee, LocalDate date, Assignment assignment) {
        var settings = calendar.lockSettingsAt(date,clock);
        if (jdbc.queryForList("""
                select id from contracts where employee_id=? and effective_period @> cast(? as date)
                    and finalized_at<=? for share
                """,Long.class,employee,date,java.sql.Timestamp.from(clock.instant())).size()!=1)
            throw new Ineligible("Thiếu hợp đồng đã chốt bao phủ ngày OT.");
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from employee_status_periods where employee_id=? and status<>'ACTIVE'
                    and daterange(effective_from,effective_to,'[)') @> cast(? as date))
                or exists(select from temporary_inactive_requests r join workflow_requests w on w.id=r.request_id
                    where r.target_employee_id=? and w.status in ('APPROVED','COMPLETED')
                      and ? between r.start_date and coalesce(r.actual_end_date,r.end_date))
                or exists(select from schedule_source_corrections where employee_id=? and work_date=?)
                """,Boolean.class,employee,date,employee,date,employee,date)))
            throw new Ineligible("Ngày OT vướng thời gian tạm nghỉ hoặc nguồn lịch đã hiệu chỉnh.");
        Long holiday = jdbc.queryForList("select id from work_calendar_days where calendar_date=?",Long.class,date)
                .stream().findFirst().orElse(null);
        var shifts = jdbc.query("""
                select r.start_time,r.end_time from work_schedule_days d left join shift_revisions r
                  on r.shift_id=d.shift_id and r.effective_period @> cast(? as date)
                where d.schedule_id=? and d.weekday=?
                """,(r,n) -> new Hours(r.getObject(1,LocalTime.class),r.getObject(2,LocalTime.class)),
                date,assignment.schedule(),date.getDayOfWeek().getValue());
        var context = holiday!=null ? HOLIDAY : shifts.isEmpty() ? SCHEDULED_DAY_OFF : NORMAL_WORKING_DAY;
        if (context==NORMAL_WORKING_DAY && shifts.stream().anyMatch(h -> h.start()==null))
            throw new ConflictException("Thiếu phiên bản ca tại ngày OT.");
        return new Day(assignment,context,holiday,settings.settingsId(),settings.timezone(),shifts);
    }

    private void conflicts(long employee, Long request, Source source, boolean submitting, Set<String> warnings) {
        var d = source.detail();
        var flags = jdbc.queryForMap("""
                with candidate as (select tstzrange(cast(? as timestamp) at time zone ?,
                        cast(? as timestamp) at time zone ?,'[)') as span)
                select exists(select from overtime_request_details o,candidate c where o.employee_id=?
                    and o.request_id is distinct from cast(? as bigint) and o.blocks_overlap and o.active_window && c.span) as ot,
                    (select max(case when l.status='APPROVED' then 2 else 1 end) from overtime_leave_intervals l,candidate c
                     where l.employee_id=? and l.leave_span && c.span) as leave_flag
                """,d.workDate().atTime(d.startTime()),source.timezone(),d.workDate().atTime(d.endTime()),source.timezone(),
                employee,request,employee);
        if (Boolean.TRUE.equals(flags.get("ot"))) warnings.add("OVERTIME_OVERLAP");
        if (Integer.valueOf(2).equals(flags.get("leave_flag"))) warnings.add("APPROVED_LEAVE_OVERLAP");
        if (submitting && (warnings.contains("OVERTIME_OVERLAP") || warnings.contains("APPROVED_LEAVE_OVERLAP")))
            throw new ConflictException("Thời gian OT trùng đơn OT hiệu lực hoặc nghỉ đã duyệt.");
        if (Integer.valueOf(1).equals(flags.get("leave_flag"))) warnings.add("LEAVE_DRAFT_OR_PENDING");
    }
}
