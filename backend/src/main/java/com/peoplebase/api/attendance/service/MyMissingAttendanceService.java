package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.MyAttendanceDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.PreviewRequest;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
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

    public MissingOptions options(LocalDate workDate,String username) {
        if(workDate==null || workDate.getYear()<1 || workDate.getYear()>9999) throw new BusinessRuleException("Ngày công không hợp lệ.");
        var actor=auth.access(username);Long employee=actor.employeeId();
        if(employee==null || !auth.canSelf(actor,MissingAttendanceService.CREATE,employee)
                || !auth.canEmployee(actor,MissingAttendanceService.CREATE,null,employee,actor.date())
                || !auth.canEmployee(actor,MissingAttendanceService.CREATE,null,employee,workDate)) throw AuthorizationService.denied();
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
            else {cutoff=workDate.plusDays(policies.getFirst());if(clock.instant().atZone(zone).toLocalDate().isAfter(cutoff)) blockers.add("Đã quá hạn yêu cầu bổ sung chấm công.");}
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
