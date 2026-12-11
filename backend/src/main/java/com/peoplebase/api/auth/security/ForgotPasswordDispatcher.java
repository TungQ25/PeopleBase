package com.peoplebase.api.auth.security;

import com.peoplebase.api.auth.service.AccountProvisioningService;
import com.peoplebase.api.common.util.TextNormalizer;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

@Component
public class ForgotPasswordDispatcher {
    private final AuthenticationRateLimiter limiter;
    private final MeterRegistry metrics;
    private final Consumer<String> work;
    private final ThreadPoolExecutor executor;
    private final AtomicInteger pending = new AtomicInteger();
    private static final long MAX_AGE = Duration.ofSeconds(60).toNanos();

    @Autowired public ForgotPasswordDispatcher(AuthenticationRateLimiter limiter, AccountProvisioningService provisioning, MeterRegistry metrics) {
        this(limiter, provisioning::requestPasswordReset, metrics);
    }
    ForgotPasswordDispatcher(AuthenticationRateLimiter limiter, Consumer<String> work, MeterRegistry metrics) {
        this.limiter = limiter; this.work = work; this.metrics = metrics;
        this.executor = new ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(100),
                r -> { Thread t = new Thread(r, "forgot-password-dispatch"); t.setDaemon(true); return t; }, new ThreadPoolExecutor.AbortPolicy());
    }
    public void submit(String username) {
        String normalized = TextNormalizer.username(username);
        try { limiter.admit(AuthenticationRateLimiter.Rule.FORGOT_IDENTIFIER, normalized); }
        catch (AuthenticationThrottleException suppressed) { count("suppressed"); return; }
        long acceptedAt = limiter.elapsedNanos();
        pending.incrementAndGet();
        try {
            executor.execute(() -> {
                try {
                    if (limiter.elapsedNanos() - acceptedAt >= MAX_AGE) { count("expired"); return; }
                    work.accept(normalized); count("completed");
                }
                catch (AuthenticationThrottleException suppressed) { count("suppressed"); }
                catch (RuntimeException failed) { count("failed"); } // No exception text: it can contain PII or transport secrets.
                finally { pending.decrementAndGet(); }
            });
            count("queued");
        } catch (RejectedExecutionException fullOrClosed) { pending.decrementAndGet(); count("suppressed"); }
    }
    private void count(String outcome) {
        try { metrics.counter("peoplebase.auth.forgot.dispatch", "outcome", outcome).increment(); }
        catch (RuntimeException instrumentationFailure) { /* Do not change the generic public response. */ }
    }
    public int queuedJobs() { return executor.getQueue().size(); }
    public int activeJobs() { return executor.getActiveCount(); }
    public int pendingJobs() { return pending.get(); }
    @PreDestroy public void close() {
        var discarded = executor.shutdownNow();
        pending.addAndGet(-discarded.size());
        for (var ignored : discarded) count("discarded");
    }
}
