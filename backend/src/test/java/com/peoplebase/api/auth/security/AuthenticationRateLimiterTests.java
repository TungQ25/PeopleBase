package com.peoplebase.api.auth.security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.assertj.core.api.Assertions.*;
import static com.peoplebase.api.auth.security.AuthenticationRateLimiter.Rule.*;

@Tag("unit")
class AuthenticationRateLimiterTests {
    final AtomicLong time = new AtomicLong();
    final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    AuthenticationRateLimiter limiter() { byte[] key = new byte[32]; new SecureRandom().nextBytes(key); return new AuthenticationRateLimiter(key, time::get, metrics, false); }
    @ParameterizedTest @EnumSource(AuthenticationRateLimiter.Rule.class)
    void exactBoundariesAndDeniedRequestsDoNotExtendPenalty(AuthenticationRateLimiter.Rule rule) {
        try (var ignored = new Noop()) {
            var l = limiter();int n=rule.windows.getFirst().limit();
            for(int i=0;i<n;i++)l.admit(rule,"subject");
            assertThatThrownBy(()->l.admit(rule,"subject")).isInstanceOfSatisfying(AuthenticationThrottleException.class,e->{assertThat(e.isUnavailable()).isFalse();assertThat(e.retryAfterSeconds()).isEqualTo(Duration.ofNanos(rule.penalty).toSeconds());});
            time.set(rule.penalty-1);assertThatThrownBy(()->l.admit(rule,"subject")).isInstanceOfSatisfying(AuthenticationThrottleException.class,e->assertThat(e.retryAfterSeconds()).isEqualTo(1));
            time.set(rule.penalty);l.admit(rule,"subject");l.close();
        }
    }
    @Test void rollingWindowDoesNotResetAtAClockBoundary() {
        var l=limiter();time.set(Duration.ofMinutes(4).toNanos());for(int i=0;i<10;i++)l.admit(LOGIN_IDENTIFIER,"user");
        time.set(Duration.ofMinutes(5).toNanos());assertThatThrownBy(()->l.admit(LOGIN_IDENTIFIER,"user")).isInstanceOf(AuthenticationThrottleException.class);
        time.set(Duration.ofMinutes(10).toNanos());l.admit(LOGIN_IDENTIFIER,"user");
    }
    @Test void multipleDimensionsReturnStrictestDeadlineAndUnavailableTakesPrecedence() {
        var l = limiter();
        for (int i = 0; i < 10; i++) {
            time.set(Duration.ofMinutes(15L * i).toNanos());
            l.admit(PASSWORD_RESET_TARGET, "target");
        }
        var subjects = new LinkedHashMap<AuthenticationRateLimiter.Rule, String>();
        subjects.put(ADMIN_RESET_ACTOR, "actor");
        subjects.put(PASSWORD_RESET_TARGET, "target");
        for (int i = 0; i < 20; i++) l.admit(ADMIN_RESET_ACTOR, "actor");
        assertThatThrownBy(() -> l.admitAll(subjects)).isInstanceOfSatisfying(AuthenticationThrottleException.class,
                e -> assertThat(e.retryAfterSeconds()).isEqualTo(86_400 - 8_100));
        l.close();
        assertThatThrownBy(() -> l.admitAll(subjects)).isInstanceOfSatisfying(AuthenticationThrottleException.class,
                e -> assertThat(e.isUnavailable()).isTrue());
    }
    @ParameterizedTest @EnumSource(value=AuthenticationRateLimiter.Rule.class,names={"FORGOT_IDENTIFIER","PASSWORD_RESET_TARGET","ACTIVATION_TARGET"})
    void dailyBudgetSurvivesShortWindowRecovery(AuthenticationRateLimiter.Rule rule) {
        var l=limiter();for(int wave=0;wave<3;wave++){time.set(Duration.ofMinutes(15L*wave).toNanos());for(int i=0;i<3;i++)l.admit(rule,"target");}
        time.set(Duration.ofMinutes(45).toNanos());l.admit(rule,"target");assertThatThrownBy(()->l.admit(rule,"target")).isInstanceOfSatisfying(AuthenticationThrottleException.class,e->assertThat(e.retryAfterSeconds()).isEqualTo(86_400-2_700));
        time.set(Duration.ofDays(1).toNanos()-1);assertThatThrownBy(()->l.admit(rule,"target")).isInstanceOfSatisfying(AuthenticationThrottleException.class,e->assertThat(e.retryAfterSeconds()).isEqualTo(1));time.set(Duration.ofDays(1).toNanos());l.admit(rule,"target");
    }
    @Test void concurrentAdmissionsCannotOvershootTheSameBucket() throws Exception {
        var l=limiter();var start=new CountDownLatch(1);var admitted=new AtomicInteger();var limited=new AtomicInteger();try(var pool=Executors.newFixedThreadPool(24)){List<Future<?>> jobs=new ArrayList<>();for(int i=0;i<100;i++)jobs.add(pool.submit(()->{try{start.await();l.admit(LOGIN_IDENTIFIER,"same");admitted.incrementAndGet();}catch(AuthenticationThrottleException e){limited.incrementAndGet();}catch(InterruptedException e){Thread.currentThread().interrupt();}}));start.countDown();for(var job:jobs)job.get(10,TimeUnit.SECONDS);}assertThat(admitted.get()).isEqualTo(10);assertThat(limited.get()).isEqualTo(90);
    }
    @Test void unknownIdentifierFloodIsBoundedAndCapacityRecoversWithoutEvictingActiveCounters() {
        var l=limiter();for(int i=0;i<10_000;i++)l.admit(LOGIN_IDENTIFIER,"unknown-"+i);assertThat(l.activeBuckets()).isEqualTo(10_000);
        assertThatThrownBy(()->l.admit(LOGIN_IDENTIFIER,"overflow")).isInstanceOfSatisfying(AuthenticationThrottleException.class,e->assertThat(e.isUnavailable()).isTrue());
        for(int i=1;i<10;i++)l.admit(LOGIN_IDENTIFIER,"unknown-0");assertThatThrownBy(()->l.admit(LOGIN_IDENTIFIER,"unknown-0")).isInstanceOfSatisfying(AuthenticationThrottleException.class,e->assertThat(e.isUnavailable()).isFalse());assertThat(l.activeBuckets()).isEqualTo(10_000);
        time.set(Duration.ofMinutes(6).toNanos());l.cleanup();assertThat(l.activeBuckets()).isZero();l.admit(LOGIN_IDENTIFIER,"recovered");
    }
    @Test void sharedTargetPurposeSeparationClosedStoreAndRestartSemantics() {
        var l=limiter();for(int i=0;i<3;i++)l.admit(PASSWORD_RESET_TARGET,"42");assertThatThrownBy(()->l.admit(PASSWORD_RESET_TARGET,"42")).isInstanceOf(AuthenticationThrottleException.class);l.admit(ACTIVATION_TARGET,"42");l.close();assertThatThrownBy(()->l.admit(LOGIN_IP,"new")).isInstanceOfSatisfying(AuthenticationThrottleException.class,e->assertThat(e.isUnavailable()).isTrue());limiter().admit(PASSWORD_RESET_TARGET,"42");
    }
    @Test void eventsExpireAt24HoursAndMetricsHaveNoSubjectLabels() {
        var l=limiter();for(int i=0;i<10;i++)l.admit(LOGIN_IDENTIFIER,"sensitive@peoplebase.test");for(int i=0;i<20;i++)assertThatThrownBy(()->l.admit(LOGIN_IDENTIFIER,"sensitive@peoplebase.test")).isInstanceOf(AuthenticationThrottleException.class);assertThat(l.securityEvents()).hasSize(1);assertThat(l.securityEvents().toString()).doesNotContain("sensitive", "peoplebase.test");
        assertThat(metrics.getMeters()).allSatisfy(m->assertThat(m.getId().getTags()).allSatisfy(t->assertThat(t.getKey()).isIn("rule","outcome")));
        time.set(Duration.ofDays(1).toNanos());assertThat(l.securityEvents()).isEmpty();
    }
    @Test void transportPeerIgnoresForwardedHeadersAndCanonicalizesAddresses() {
        var p=new TransportPeerResolver();var r=new MockHttpServletRequest();r.setRemoteAddr("192.0.2.1");r.addHeader("X-Forwarded-For","198.51.100.2");r.addHeader("Forwarded","for=203.0.113.2");r.addHeader("X-Real-IP","127.0.0.1");assertThat(p.resolve(r)).isEqualTo(p.canonical("::ffff:192.0.2.1"));assertThat(p.canonical("2001:db8::1")).isEqualTo(p.canonical("2001:0db8:0:0:0:0:0:1"));assertThat(p.canonical("2001:db8::2")).isNotEqualTo(p.canonical("2001:db8::1"));assertThatThrownBy(()->p.canonical("untrusted.example")).isInstanceOf(AuthenticationThrottleException.class);
    }
    @Test void forwardedConfigurationAndReusedSecretsAreRejectedWithoutLoggingValues() {
        assertThatThrownBy(()->AuthenticationRateConfiguration.directPeerMode(new MockEnvironment().withProperty("server.forward-headers-strategy","NATIVE")).postProcessBeanFactory(new DefaultListableBeanFactory())).isInstanceOf(IllegalStateException.class);
        byte[] key=new byte[32];new SecureRandom().nextBytes(key);String secret=Base64.getEncoder().encodeToString(key);var config=new AuthenticationRateConfiguration();assertThatThrownBy(()->config.authenticationRateLimiter(secret,"",new JwtProperties(secret,Duration.ofHours(8)),metrics)).isInstanceOf(IllegalStateException.class).hasMessageNotContaining(secret);
        assertThatThrownBy(()->config.authenticationRateLimiter("",secret,new JwtProperties(secret,Duration.ofHours(8)),metrics)).isInstanceOf(IllegalStateException.class);
    }
    private static final class Noop implements AutoCloseable { public void close() {} }
}
