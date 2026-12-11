package com.peoplebase.api.auth.security;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongSupplier;

/** Single-JVM request admission. No Account state, credential, or permission is mutated. */
public final class AuthenticationRateLimiter {
    public record Window(int limit, Duration duration) {}
    public enum Rule {
        LOGIN_IP(Duration.ofMinutes(5), new Window(300, Duration.ofMinutes(5))),
        LOGIN_IDENTIFIER(Duration.ofMinutes(5), new Window(10, Duration.ofMinutes(5))),
        FORGOT_IP(Duration.ofMinutes(15), new Window(30, Duration.ofMinutes(15))),
        FORGOT_IDENTIFIER(Duration.ofMinutes(15), new Window(3, Duration.ofMinutes(15)), new Window(10, Duration.ofDays(1))),
        ADMIN_RESET_IP(Duration.ofMinutes(15), new Window(60, Duration.ofMinutes(15))),
        ADMIN_RESET_ACTOR(Duration.ofMinutes(15), new Window(20, Duration.ofMinutes(15))),
        RESEND_IP(Duration.ofMinutes(15), new Window(60, Duration.ofMinutes(15))),
        RESEND_ACTOR(Duration.ofMinutes(15), new Window(30, Duration.ofMinutes(15))),
        PASSWORD_RESET_TARGET(Duration.ofMinutes(15), new Window(3, Duration.ofMinutes(15)), new Window(10, Duration.ofDays(1))),
        ACTIVATION_TARGET(Duration.ofMinutes(15), new Window(3, Duration.ofMinutes(15)), new Window(10, Duration.ofDays(1)));

        final long penalty, longestWindow;
        final List<Window> windows;
        Rule(Duration penalty, Window... windows) {
            this.penalty = penalty.toNanos(); this.windows = List.of(windows);
            this.longestWindow = this.windows.stream().mapToLong(w -> w.duration().toNanos()).max().orElseThrow();
        }
    }

    public record ThrottleEvent(Instant occurredAt, Rule rule, String outcome) {}
    private record StoredEvent(long at, ThrottleEvent value) {}
    private static final long MINUTE = Duration.ofMinutes(1).toNanos(), DAY = Duration.ofDays(1).toNanos();
    private static final int CAPACITY = 10_000;
    private final Map<String, Bucket> buckets = new HashMap<>();
    private final Deque<StoredEvent> events = new ArrayDeque<>();
    private final EnumMap<Rule, Long> unavailableEvents = new EnumMap<>(Rule.class);
    private final SecretKeySpec secret;
    private final LongSupplier ticker;
    private final MeterRegistry metrics;
    private final ScheduledExecutorService cleaner;
    private boolean closed;

    public AuthenticationRateLimiter(byte[] secret, MeterRegistry metrics) {
        this(secret, elapsedTicker(), metrics, true);
    }

    AuthenticationRateLimiter(byte[] secret, LongSupplier ticker, MeterRegistry metrics, boolean backgroundCleanup) {
        if (secret.length < 32) throw new IllegalArgumentException("Configure an independent limiter secret of at least 32 bytes.");
        this.secret = new SecretKeySpec(secret.clone(), "HmacSHA256"); this.ticker = ticker; this.metrics = metrics;
        cleaner = backgroundCleanup ? Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "auth-rate-cleanup"); t.setDaemon(true); return t;
        }) : null;
        if (cleaner != null) cleaner.scheduleWithFixedDelay(this::cleanup, 60, 60, TimeUnit.SECONDS);
    }

    private static LongSupplier elapsedTicker() { long start = System.nanoTime(); return () -> System.nanoTime() - start; }
    public long elapsedNanos() { return ticker.getAsLong(); }

    public void admit(Rule rule, String subject) {
        try { admitChecked(rule, subject); }
        catch (AuthenticationThrottleException failure) { throw failure; }
        catch (RuntimeException failure) { throw AuthenticationThrottleException.unavailable(); }
    }

    /** Check ordered dimensions and report the strictest deadline; previous admissions are not refunded. */
    public synchronized void admitAll(Map<Rule, String> subjects) {
        AuthenticationThrottleException denied = null;
        for (var subject : subjects.entrySet()) {
            try { admit(subject.getKey(), subject.getValue()); }
            catch (AuthenticationThrottleException failure) {
                if (denied == null || failure.isUnavailable()
                        || (!denied.isUnavailable() && failure.retryAfterSeconds() > denied.retryAfterSeconds()))
                    denied = failure;
            }
        }
        if (denied != null) throw denied;
    }
    private void admitChecked(Rule rule, String subject) {
        final String key;
        try {
            Mac mac = Mac.getInstance("HmacSHA256"); mac.init(secret);
            key = Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal((rule.name() + ":" + subject).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) { throw AuthenticationThrottleException.unavailable(); }
        synchronized (this) {
            long now = elapsedNanos();
            if (closed) { recordUnavailable(rule, now); throw AuthenticationThrottleException.unavailable(); }
            Bucket b = buckets.get(key);
            if (b != null && now >= b.expiresAt) { buckets.remove(key); b = null; }
            if (b == null) {
                if (buckets.size() >= CAPACITY) cleanupAt(now);
                if (buckets.size() >= CAPACITY) { recordUnavailable(rule, now); throw AuthenticationThrottleException.unavailable(); }
                b = new Bucket(rule); buckets.put(key, b);
            }
            while (!b.admissions.isEmpty() && b.admissions.peekFirst() <= now - rule.longestWindow) b.admissions.removeFirst();
            if (b.blockedUntil > now) { denied(b, now); throw AuthenticationThrottleException.limited(b.blockedUntil - now); }
            long windowDeadline = 0;
            for (Window w : rule.windows) {
                long oldest = 0; int count = 0;
                for (long at : b.admissions) if (at > now - w.duration().toNanos()) { if (count == 0) oldest = at; count++; }
                if (count >= w.limit()) windowDeadline = Math.max(windowDeadline, oldest + w.duration().toNanos());
            }
            if (windowDeadline != 0) {
                b.blockedUntil = Math.max(now + rule.penalty, windowDeadline);
                b.expiresAt = Math.max(b.lastAdmission + rule.longestWindow, b.blockedUntil) + MINUTE;
                denied(b, now); throw AuthenticationThrottleException.limited(b.blockedUntil - now);
            }
            b.admissions.addLast(now); b.lastAdmission = now;
            b.expiresAt = Math.max(now + rule.longestWindow, b.blockedUntil) + MINUTE;
            count(rule, "admitted");
        }
    }

    private void denied(Bucket b, long now) {
        count(b.rule, "limited");
        if (b.lastEvent == Long.MIN_VALUE || now - b.lastEvent >= MINUTE) {
            recordEvent(b.rule, "limited", now); b.lastEvent = now;
        }
    }
    private void recordUnavailable(Rule rule, long now) {
        count(rule, "unavailable"); Long last = unavailableEvents.get(rule);
        if (last == null || now - last >= MINUTE) { recordEvent(rule, "unavailable", now); unavailableEvents.put(rule, now); }
    }
    private void recordEvent(Rule rule, String outcome, long now) {
        while (!events.isEmpty() && events.peekFirst().at <= now - DAY) events.removeFirst();
        // Development security events are ephemeral and contain no subject, IP, HMAC, or request body.
        if (events.size() < CAPACITY) events.addLast(new StoredEvent(now, new ThrottleEvent(Instant.now(), rule, outcome)));
        else count(rule, "event_capacity");
    }
    private void count(Rule rule, String outcome) {
        try { metrics.counter("peoplebase.auth.admission", "rule", rule.name(), "outcome", outcome).increment(); }
        catch (RuntimeException instrumentationFailure) { /* Admission state remains authoritative. */ }
    }
    public synchronized void cleanup() { cleanupAt(elapsedNanos()); }
    private void cleanupAt(long now) {
        buckets.values().removeIf(b -> now >= b.expiresAt);
        while (!events.isEmpty() && events.peekFirst().at <= now - DAY) events.removeFirst();
    }
    public synchronized int activeBuckets() { return buckets.size(); }
    public synchronized List<ThrottleEvent> securityEvents() { cleanupAt(elapsedNanos()); return events.stream().map(StoredEvent::value).toList(); }
    @PreDestroy public synchronized void close() { closed = true; if (cleaner != null) cleaner.shutdownNow(); }

    private static final class Bucket {
        final Rule rule; final Deque<Long> admissions = new ArrayDeque<>();
        long blockedUntil, expiresAt, lastAdmission, lastEvent = Long.MIN_VALUE;
        Bucket(Rule rule) { this.rule = rule; }
    }
}
