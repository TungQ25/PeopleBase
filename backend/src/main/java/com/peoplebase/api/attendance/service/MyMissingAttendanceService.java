package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.MyAttendanceDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.Page;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.PreviewRequest;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import java.time.*;
import java.sql.Timestamp;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ,propagation=Propagation.REQUIRES_NEW)
public class MyMissingAttendanceService {
    private final AuthorizationService auth;
    private final ScheduledShiftPreviewService schedules;
    private final MissingAttendanceService missing;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final EmployeeRepository employees;

    public MissingOptions options(LocalDate workDate,String username) {
        validateDate(workDate);
        var actor=auth.access(username);Long employee=actor.employeeId();
        if(employee==null || !auth.canSelf(actor,MissingAttendanceService.CREATE,employee)
                || !auth.canEmployee(actor,MissingAttendanceService.CREATE,null,employee,actor.date())
                || !auth.canEmployee(actor,MissingAttendanceService.CREATE,null,employee,workDate)) throw AuthorizationService.denied();
        return project(employee,workDate,username,false);
    }

    public MissingOptions onBehalfOptions(Long employee,LocalDate workDate,String username) {
        validateDate(workDate);
        missing.checkOnBehalf(auth.access(username).withoutSelfGrants(),employee,workDate);
        return project(employee,workDate,username,true);
    }

    public Page<AttendanceRequestQueue.Person> onBehalfTargets(LocalDate workDate,String search,int page,int size,String username) {
        validateDate(workDate);
        if (page<0 || size<1 || size>100 || search.length()>150) throw new BusinessRuleException("Bộ lọc hoặc phân trang không hợp lệ.");
        var actor=auth.access(username).withoutSelfGrants();
        if (!actor.has(MissingAttendanceService.CREATE)) throw AuthorizationService.denied();
        var scope=auth.employeeScope(actor,MissingAttendanceService.CREATE,null);
        if (!actor.date().equals(workDate)) scope=scope.and(auth.employeeScope(actor,MissingAttendanceService.CREATE,null,workDate));
        String term=AttendanceRequestQueue.normalize(search.strip());
        var people=employees.findAll(scope).stream()
                .filter(e -> AttendanceRequestQueue.normalize(e.getFullName()+" "+e.getEmployeeCode()).contains(term))
                .filter(e -> missing.canSubmitOnBehalf(actor,e.getId(),workDate))
                .sorted(Comparator.comparing(e -> e.getEmployeeCode()))
                .map(e -> new AttendanceRequestQueue.Person(e.getId(),e.getFullName(),e.getEmployeeCode())).toList();
        int from=(int)Math.min((long)page*size,people.size());
        return new Page<>(page,size,people.size(),people.subList(from,(int)Math.min((long)from+size,people.size())));
    }

    private void validateDate(LocalDate workDate) {
        if(workDate==null || workDate.getYear()<1 || workDate.getYear()>9999) throw new BusinessRuleException("Ngày công không hợp lệ.");
    }

    private MissingOptions project(Long employee,LocalDate workDate,String username,boolean onBehalf) {
        var day=schedules.project(employee,new PreviewRequest(workDate,workDate.plusDays(1)),username,
                MissingAttendanceService.CREATE,null,false,false).days().getFirst();
        var blockers=new ArrayList<String>();
        if(!day.diagnostics().isEmpty()) blockers.add("Nguồn lịch chưa đủ hoặc đang cần đối soát.");
        String timezone=day.settings()==null?null:day.settings().timezone();
        LocalDate cutoff=null;String offset=null;
        if(timezone!=null) {
            var zone=ZoneId.of(timezone);offset=workDate.atStartOfDay(zone).getOffset().getId();
            var policies=jdbc.queryForList("select missing_cutoff_days from attendance_policy_versions where effective_period @> ?::date and approved_at<=?",
                    Integer.class,workDate,Timestamp.from(clock.instant()));
            if(policies.size()!=1) blockers.add("Chưa xác định được chính sách chấm công.");
            else {
                cutoff=workDate.plusDays(policies.getFirst());
                if(!onBehalf && clock.instant().atZone(zone).toLocalDate().isAfter(cutoff))
                    blockers.add("Đã quá hạn yêu cầu bổ sung chấm công.");
            }
            if(workDate.isAfter(clock.instant().atZone(zone).toLocalDate())) blockers.add("Chưa đến ngày công; không gửi yêu cầu cho tương lai.");
        } else blockers.add("Chưa xác định được múi giờ nghiệp vụ.");
        if(day.contexts().stream().anyMatch(Set.of("ACTUAL_JOIN_UNCONFIRMED","BEFORE_ACTUAL_JOIN","ONBOARDING_CLOSED","AFTER_APPROVED_LWD")::contains))
            blockers.add("Ngày công không thuộc thời gian làm việc đủ điều kiện.");
        var choices=new ArrayList<MissingShift>();
        if(day.settings()!=null && day.diagnostics().isEmpty()) for(var candidate:day.candidates()) {
            if(candidate.revision()==null) continue;
            var stored=day.storedShifts().stream().filter(s -> s.slot()==candidate.slot()
                    && (day.sourceCorrectionId()!=null || Boolean.TRUE.equals(s.matchesPreviewSources()))).toList();
            if(stored.size()!=1) continue;
            var r=candidate.revision();
            choices.add(new MissingShift(stored.getFirst().id(),candidate.slot().name(),r.startTime(),r.endTime(),
                    r.checkinFrom(),r.checkinTo(),r.checkoutFrom(),r.checkoutTo(),missing.availableEvents(employee,day,stored.getFirst().id(),candidate)));
        }
        if(choices.isEmpty()) blockers.add("Chưa có ca được lưu hợp lệ cho ngày này.");
        return new MissingOptions(workDate,timezone,offset,cutoff,day.sourceCorrectionId(),List.copyOf(blockers),List.copyOf(choices));
    }
}
