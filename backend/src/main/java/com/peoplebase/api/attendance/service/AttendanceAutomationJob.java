package com.peoplebase.api.attendance.service;

import com.peoplebase.api.employee.service.EmployeeIdentityService;
import java.time.Clock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnBooleanProperty(name="spring.flyway.enabled",matchIfMissing=true)
@ConditionalOnProperty(name="app.attendance.automation.enabled",havingValue="true")
@Slf4j
public class AttendanceAutomationJob {
    private final AttendanceAutomationService service;
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final String actor;
    private final int days;
    public AttendanceAutomationJob(AttendanceAutomationService service,EmployeeIdentityService calendar,Clock clock,
            @Value("${app.attendance.automation.actor:}") String actor,@Value("${app.attendance.automation.lookback-days:0}") int days) {
        if(actor.isBlank() || days<1 || days>366)throw new IllegalStateException("Automation requires an existing authorized actor and explicit lookback-days (1–366).");
        this.service=service;this.calendar=calendar;this.clock=clock;this.actor=actor;this.days=days;
    }
    @Scheduled(fixedDelayString="${app.attendance.automation.delay-ms:60000}")
    public void tick() {
        try {
            var today=calendar.businessDateContext(clock).date();
            service.scan(today.minusDays(days-1),today.plusDays(1),actor);
        }catch(RuntimeException error){log.error("Attendance discovery failed ({})",error.getClass().getSimpleName());}
        try {
            service.drain(25,actor);
        }catch(RuntimeException error){log.error("Attendance automation pass failed; durable work remains queued ({})",error.getClass().getSimpleName());}
    }
}
