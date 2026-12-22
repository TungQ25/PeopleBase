package com.peoplebase.api.leave.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnBooleanProperty(name="spring.flyway.enabled", matchIfMissing=true)
@ConditionalOnProperty(name="app.leave.activation.enabled", matchIfMissing=true)
@RequiredArgsConstructor
@Slf4j
public class LeaveActivationJob {
    private final LeaveAssignmentChecks checks;

    @Scheduled(fixedDelay = 60000)
    public void activate() {
        var pending = checks.pending();
        if (pending.isEmpty()) return;
        var today = checks.today();
        for (var due : pending) {
            if (due.from().isAfter(today)) break;
            try {
                checks.verify(due);
            } catch (RuntimeException ex) {
                log.error("Leave assignment check {} failed, will retry", due.id(), ex);
            }
        }
    }
}
