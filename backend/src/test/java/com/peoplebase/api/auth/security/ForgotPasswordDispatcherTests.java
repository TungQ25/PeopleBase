package com.peoplebase.api.auth.security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class ForgotPasswordDispatcherTests {
    final AtomicLong time=new AtomicLong();final SimpleMeterRegistry metrics=new SimpleMeterRegistry();
    AuthenticationRateLimiter limiter(){byte[] key=new byte[32];new SecureRandom().nextBytes(key);return new AuthenticationRateLimiter(key,time::get,metrics,false);}
    @Test void twoWorkersQueue100ExpiryAndRecoveryAreBounded()throws Exception{
        var limiter=limiter();var entered=new CountDownLatch(2);var release=new CountDownLatch(1);var worked=new AtomicInteger();var dispatcher=new ForgotPasswordDispatcher(limiter,s->{entered.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}worked.incrementAndGet();},metrics);
        try{dispatcher.submit("first");dispatcher.submit("second");assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();for(int i=0;i<100;i++)dispatcher.submit("queued-"+i);assertThat(dispatcher.queuedJobs()).isEqualTo(100);dispatcher.submit("overflow");assertThat(dispatcher.queuedJobs()).isEqualTo(100);assertThat(dispatcher.pendingJobs()).isEqualTo(102);time.set(Duration.ofSeconds(60).toNanos());release.countDown();await(()->dispatcher.pendingJobs()==0);assertThat(worked.get()).isEqualTo(2);assertThat(metrics.get("peoplebase.auth.forgot.dispatch").tag("outcome","expired").counter().count()).isEqualTo(100);dispatcher.submit("recovered");await(()->dispatcher.pendingJobs()==0);assertThat(worked.get()).isEqualTo(3);
        }finally{release.countDown();dispatcher.close();limiter.close();}
    }
    @Test void knownAndUnknownFollowSameNormalizedAdmissionBoundaryAndFailureIsSuppressed()throws Exception{
        var l=limiter();var calls=new ConcurrentLinkedQueue<String>();var threads=new ConcurrentLinkedQueue<String>();var dispatcher=new ForgotPasswordDispatcher(l,s->{calls.add(s);threads.add(Thread.currentThread().getName());if(s.equals("unknown"))throw new IllegalStateException("not logged sensitive data");},metrics);
        // Executor active/queue counters are sampled separately: dequeue can make both zero before beforeExecute.
        // pendingJobs is incremented before dispatch and decremented only after outcome accounting completes.
        try{for(int i=0;i<4;i++){dispatcher.submit(" KNOWN ");dispatcher.submit(" UNKNOWN ");}await(()->dispatcher.pendingJobs()==0);assertThat(calls.stream().filter("known"::equals).count()).isEqualTo(3);assertThat(calls.stream().filter("unknown"::equals).count()).isEqualTo(3);assertThat(threads).allMatch(t->t.startsWith("forgot-password-dispatch"));l.close();dispatcher.submit("no-store");assertThat(calls).doesNotContain("no-store");dispatcher.close();dispatcher.submit("closed-queue");assertThat(dispatcher.queuedJobs()).isZero();}finally{dispatcher.close();l.close();}
    }
    @Test void shutdownInterruptsWorkersDiscardsPendingJobsAndRejectsNewWork() throws Exception {
        var l = limiter();
        var entered = new CountDownLatch(2);
        var interrupted = new CountDownLatch(2);
        var dispatcher = new ForgotPasswordDispatcher(l, subject -> {
            entered.countDown();
            try { new CountDownLatch(1).await(); }
            catch (InterruptedException stopped) { interrupted.countDown(); Thread.currentThread().interrupt(); }
        }, metrics);
        try {
            dispatcher.submit("worker-1"); dispatcher.submit("worker-2");
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            dispatcher.submit("waiting");
            dispatcher.close();
            assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
            await(() -> dispatcher.pendingJobs() == 0);
            assertThat(dispatcher.queuedJobs()).isZero();
            dispatcher.submit("after-close");
            assertThat(dispatcher.pendingJobs()).isZero();
            assertThat(metrics.get("peoplebase.auth.forgot.dispatch").tag("outcome", "discarded").counter().count()).isEqualTo(1);
        } finally { dispatcher.close(); l.close(); }
    }
    private void await(BooleanSupplier ready)throws Exception{long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);while(!ready.getAsBoolean()){if(System.nanoTime()>deadline)throw new AssertionError("Worker state not reached");Thread.sleep(5);}}
}
