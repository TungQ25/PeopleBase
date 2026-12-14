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
          try {
            consumers.refresh(claim.employee(),claim.date(),username);
            if("CALCULATED".equals(processor.process(claim,username)))calculated++;else waiting++;
          }catch(RuntimeException error) {
            failed++;
            String code=error instanceof AttendanceCalculationNotReadyException notReady?notReady.code():"COMMAND_REJECTED";
            try{queue.failed(claim,code,username);}catch(RuntimeException lostAuthority){log.warn("Automation claim {} remains fenced until recovery",claim.id());}
          }
          try {
            int errors=overtime.processDay(claim.employee(),claim.date(),username).failed();overtimeFailed+=errors;
            if(errors>0)queue.retryOvertime(claim,username);
          }catch(RuntimeException error) {
            overtimeFailed++;
            try{queue.retryOvertime(claim,username);}catch(RuntimeException unavailable){log.warn("OT retry will recover on a subsequent source scan");}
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
