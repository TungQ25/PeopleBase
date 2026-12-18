package com.peoplebase.api;

import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.common.exception.ConflictException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("integration")
@Tag("h2")
@Tag("concurrency")
class AccountLifecycleConcurrencyTests extends LifecycleTestSupport {

    @Test
    void concurrentSameNameCreatesDistinctIdentifiersAndProvisioningIsIdempotent() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> employeeService.create(request(tag + "a", "INTERN"), actor).employee());
            var b = pool.submit(() -> employeeService.create(request(tag + "b", "INTERN"), actor).employee());
            var first = a.get(15, TimeUnit.SECONDS);
            var second = b.get(15, TimeUnit.SECONDS);
            assertThat(first.companyEmail()).isNotEqualTo(second.companyEmail());
            assertThat(first.employeeCode()).isNotEqualTo(second.employeeCode());

            Callable<Long> provision = () -> employeeService.retryProvision(first.id(), actor).employee().accountId();
            var results = pool.invokeAll(List.of(provision, provision));
            assertThat(results.getFirst().get()).isNotNull().isEqualTo(results.getLast().get());
            assertThat(employeeService.getById(first.id(), actor).accountStatus()).isEqualTo(AccountStatus.PENDING_ACTIVATION);
        }
    }

    @Test
    void concurrentProfileWritesAcceptExactlyOneVersion() throws Exception {
        var employee = employeeService.create(request(tag, "INTERN"), actor).employee();
        Callable<Boolean> change = () -> {
            try {
                employeeService.update(employee.id(), update(employee, Thread.currentThread().getName()), actor);
                return true;
            } catch (ConflictException conflict) {
                return false;
            }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var results = pool.invokeAll(List.of(change, change));
            assertThat(results.getFirst().get()).isNotEqualTo(results.getLast().get());
        }
    }
}
