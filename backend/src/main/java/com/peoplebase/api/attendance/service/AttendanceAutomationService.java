package com.peoplebase.api.attendance.service;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class AttendanceAutomationService {
    private final AttendanceAutomationQueue queue;
    private final AttendanceAutomationProcessor processor;
    private final com.peoplebase.api.overtime.service.OvertimeAutomationService overtime;
    private final ScheduleConsumerReconciliationService consumers;
    public record Batch(int claimed,int calculated,int waiting,int failed,int overtimeFailed) {}
    public Batch drain(int limit,String username) {
        var claims=queue.claim(limit,username);int calculated=0,waiting=0,failed=0,overtimeFailed=0;
        for(var claim:claims) {
          boolean attendanceReady=false;
          try {
            consumers.refresh(claim.employee(),claim.date(),username);
            attendanceReady="CALCULATED".equals(processor.process(claim,username));
            if(attendanceReady)calculated++;else waiting++;
          }catch(RuntimeException error) {
            failed++;
            String code=error instanceof AttendanceCalculationNotReadyException notReady?notReady.code():"COMMAND_REJECTED";
            try{queue.failed(claim,code,username);}catch(RuntimeException lostAuthority){log.warn("Automation claim {} remains fenced until recovery",claim.id());}
          }
          int errors;
          try {
            errors=overtime.processDay(claim.employee(),claim.date(),username).failed();
          }catch(RuntimeException error) {
            errors=1;
          }
          overtimeFailed+=errors;
          if(attendanceReady) {
            try{queue.finishOvertime(claim,errors==0,username);}
            catch(RuntimeException unavailable){log.warn("Automation claim {} pending recovery after OT",claim.id());}
          }
        }
        return new Batch(claims.size(),calculated,waiting,failed,overtimeFailed);
    }
    public int scan(LocalDate from,LocalDate to,String username) {
        int queued=0;
        for(var day:queue.discover(from,to,username))try {
            var key=UUID.nameUUIDFromBytes((username+"/"+day.employee()+"/"+day.date()+"/"+day.key()).getBytes(StandardCharsets.UTF_8));
            queue.enqueue(day.employee(),day.date(),day.date().plusDays(1),key,"Source/shift-end reconciliation",username);queued++;
        }catch(RuntimeException unavailable){log.warn("Attendance source could not be queued; next scan will recheck ({})",unavailable.getClass().getSimpleName());}
        return queued;
    }
}
