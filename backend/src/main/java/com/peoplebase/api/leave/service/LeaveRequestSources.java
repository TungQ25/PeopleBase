package com.peoplebase.api.leave.service;

import com.peoplebase.api.attendance.repository.AssignmentSourceRepository;
import com.peoplebase.api.attendance.service.WorkCalendarDateLock;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.*;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.service.EmployeeAssignmentService;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class LeaveRequestSources {
    record Slot(Detail detail, long shiftId) {}
    record Window(int months, LocalTime morning, LocalTime afternoon, LocalTime day) {}
    private final JdbcTemplate jdbc;
    private final WorkCalendarDateLock dates;
    private final AuthorizationService auth;
    private final EmployeeAssignmentService organization;
    private final AssignmentSourceRepository lifecycle;
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final EntityManager em;

    void authorize(Access actor, Long employee, LocalDate date) {
        boolean self = employee.equals(actor.employeeId());
        String permission = self ? "leave.create" : "leave.create_for_others";
        if (!auth.canEmployee(actor,permission,"leave.request_protected",employee,date))
            throw AuthorizationService.denied();
    }

    List<Detail> expand(List<Detail> details) {
        Set<Detail> slots = new TreeSet<>(Comparator.comparing(Detail::date).thenComparing(Detail::unit));
        for (var d : details) {
            if (d.date().getYear()<1 || d.date().getYear()>9999)
                throw new BusinessRuleException("Ngày nghỉ không hợp lệ.");
            var units = d.unit()==Unit.DAY ? List.of(Unit.MORNING_SHIFT,Unit.AFTERNOON_SHIFT) : List.of(d.unit());
            for (var unit : units)
                if (!slots.add(new Detail(d.date(),unit))) throw new BusinessRuleException("Ca nghỉ bị trùng.");
        }
        return List.copyOf(slots);
    }

    void window(List<Detail> details, BusinessDateContext now) {
        var config = jdbc.queryForObject("""
                select max_advance_months,morning_cutoff,afternoon_cutoff,day_cutoff from organization_settings where id=?
                """, (rs,n) -> new Window(rs.getInt(1),rs.getObject(2,LocalTime.class),
                rs.getObject(3,LocalTime.class),rs.getObject(4,LocalTime.class)),now.settingsId());
        var last = YearMonth.from(now.date()).plusMonths(config.months()).atEndOfMonth();
        var minute = now.checkedAt().atZone(ZoneId.of(now.timezone())).toLocalTime().truncatedTo(ChronoUnit.MINUTES);
        for (var d : details) {
            var cutoff = switch (d.unit()) {
                case DAY -> config.day();
                case MORNING_SHIFT -> config.morning();
                case AFTERNOON_SHIFT -> config.afternoon();
            };
            if (d.date().isBefore(now.date()) || d.date().isAfter(last)
                    || (d.date().equals(now.date()) && minute.isAfter(cutoff)))
                throw new BusinessRuleException("Ngày hoặc giờ đăng ký ngoài thời hạn cho phép.");
        }
    }

    List<Slot> resolve(Long employee, Access actor, BusinessDateContext now, List<Detail> details,
                       Set<String> warnings) {
        return resolve(employee,actor,now,details,warnings,null);
    }

    List<Slot> resolve(Long employee, Access actor, BusinessDateContext now, List<Detail> details,
                       Set<String> warnings, Long ownRequest) {
        return resolve(employee,actor,now,details,warnings,ownRequest,false);
    }

    Slot historical(Long employee, Access actor, BusinessDateContext now, Detail detail, Long request) {
        return resolve(employee,actor,now,List.of(detail),new HashSet<>(),request,true).getFirst();
    }

    private List<Slot> resolve(Long employee, Access actor, BusinessDateContext now, List<Detail> details,
                               Set<String> warnings, Long ownRequest, boolean historical) {
        var target = em.find(Employee.class, employee);
        em.refresh(target);
        if ((!historical && target.getStatus()!=EmployeeStatus.ACTIVE) || target.getActualJoinDate()==null
                || target.getActualJoinDate().isAfter(now.date()) || target.getOnboardingClosedAt()!=null)
            throw new ConflictException("Nhân viên không đủ điều kiện đăng ký nghỉ.");
        var current = organization.effectiveAssignment(employee,now.date());
        if (!historical && (current==null || current.getManagementLevel()==ManagementLevel.CEO))
            throw new ConflictException("Thiếu phân công hợp lệ hoặc nhân viên là CEO.");
        var last = lifecycle.approvedLastWorkingDates(employee);
        var slots = new ArrayList<Slot>();
        for (var date : details.stream().map(Detail::date).distinct().sorted().toList()) {
            dates.lock(date);
            if (ownRequest==null) authorize(actor,employee,date);
            var assignment = organization.effectiveAssignment(employee,date);
            if (assignment==null || assignment.getManagementLevel()==ManagementLevel.CEO
                    || historical && date.isBefore(target.getActualJoinDate())
                    || target.getTerminationDate()!=null && date.isAfter(target.getTerminationDate())
                    || last.size()>1 || last.stream().anyMatch(x -> x.getLastWorkingDate()==null || date.isAfter(x.getLastWorkingDate()))
                    || lifecycle.hasUnpublishedPlan(employee,date))
                throw new ConflictException("Cần đối chiếu phân công hoặc thời gian làm việc của nhân viên.");
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    select exists(select from employee_status_periods where employee_id=? and status='TEMPORARILY_INACTIVE'
                        and daterange(effective_from,effective_to,'[)') @> cast(? as date))
                    or exists(select from temporary_inactive_requests r join workflow_requests w on w.id=r.request_id
                        where r.target_employee_id=? and w.status in ('APPROVED','APPLIED','COMPLETED')
                        and ? between r.start_date and coalesce(r.actual_end_date,r.end_date))
                    or exists(select from schedule_source_corrections where employee_id=? and work_date=?)
                    """,Boolean.class,employee,date,employee,date,employee,date)))
                throw new ConflictException("Ngày nghỉ trùng thời gian tạm nghỉ hoặc nguồn lịch đã được hiệu chỉnh.");
            var settings = calendar.lockSettingsAt(date,clock);
            for (var detail : details) {
                if (date.equals(detail.date())) slots.add(resolveSlot(employee,detail,settings.settingsId(),warnings,ownRequest));
            }
        }
        return slots;
    }

    private Slot resolveSlot(Long employee, Detail detail, Long settings, Set<String> warnings, Long ownRequest) {
        var matches = jdbc.query("""
                select s.id, exists(select from leave_current_days d where d.employee_id=s.employee_id
                    and d.work_date=s.work_date and d.slot=s.slot and d.blocks_overlap
                    and d.request_id is distinct from cast(? as bigint)) occupied,
                    exists(select from attendance_periods p join attendance_cycle_schedules cs on cs.cycle_id=p.cycle_id
                        where cs.schedule_id=s.schedule_id and cs.effective_period @> s.work_date
                        and p.period_span @> s.work_date and p.state='FINALIZED') sealed,
                    (select max(case when w.status in ('APPROVED','COMPLETED') then 2 else 1 end)
                     from overtime_request_details o join workflow_requests w on w.id=o.request_id
                     where o.employee_id=s.employee_id and w.status in ('DRAFT','PENDING','APPROVED','COMPLETED')
                       and (case when w.status in ('APPROVED','COMPLETED') then coalesce(o.approved_span,o.requested_span)
                            else o.requested_span end) && tstzrange(
                            (s.work_date+r.start_time) at time zone s.business_timezone,
                            (s.work_date+r.end_time) at time zone s.business_timezone,'[)')) ot
                from scheduled_shifts s join shift_revisions r on r.id=s.shift_revision_id
                where s.employee_id=? and s.work_date=? and s.slot=? and s.organization_settings_id=?
                    and not s.is_holiday and not exists(select from work_calendar_days c where c.calendar_date=s.work_date)
                order by s.revision_no desc limit 1 for share of s,r
                """, (rs,n) -> {
            if (rs.getBoolean("occupied") || rs.getBoolean("sealed") || rs.getInt("ot")==2)
                throw new ConflictException("Ca đã có đơn nghỉ, trùng OT đã duyệt hoặc kỳ công đã chốt.");
            if (rs.getInt("ot")==1) warnings.add("OVERTIME_DRAFT_OR_PENDING");
            return new Slot(detail,rs.getLong("id"));
        },ownRequest,employee,detail.date(),detail.unit().name(),settings);
        if (matches.isEmpty()) throw new BusinessRuleException("Không có ca làm việc hợp lệ cho ngày nghỉ đã chọn.");
        return matches.getFirst();
    }
}
