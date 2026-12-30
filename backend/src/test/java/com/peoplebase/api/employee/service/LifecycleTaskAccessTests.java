package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.*;
import com.peoplebase.api.organization.enums.ManagementLevel;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.peoplebase.api.auth.enums.DataScopeType.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@Tag("unit")
class LifecycleTaskAccessTests {
    private static final LocalDate DAY=LocalDate.of(2026,12,30);
    private final LifecycleTaskAccess access=new LifecycleTaskAccess(mock(AuthorizationService.class),mock(JdbcTemplate.class));
    private Access actor(Grant... grants) {return new Access(10L,100L,false,DAY,ManagementLevel.TEAM_MANAGER,
            17L,3L,3L,List.of("CUSTOM"),List.of(grants));}
    private LifecycleTaskAccess.Target target(boolean protectedTarget,long employee) {
        return new LifecycleTaskAccess.Target(employee,DAY,List.of(new Location(17L,3L)),protectedTarget);
    }
    @ParameterizedTest
    @CsvSource({"17,17,true","17,18,false","18,17,false","18,18,false"})
    void oneGrantMustCoverSourceAndCurrentLocation(long previous,long current,boolean expected) {
        var actor=actor(new Grant("lifecycle_task.manage",TEAM,"TEAM_MANAGER"),new Grant("employee.view",ORGANIZATION,"WIDE_READER"));
        assertThat(LifecycleTaskAccess.covers(actor,"lifecycle_task.manage",List.of(new Location(previous,3L),new Location(current,3L))))
                .isEqualTo(expected);
    }
    @Test void taskViewDoesNotBorrowProfileOrLifecycleRights() {
        var actor=actor(new Grant("lifecycle_task.view",ORGANIZATION,"CUSTOM"));
        assertThat(access.read(actor,target(false,200))).isFalse();
    }
    @Test void selfGrantNeverSuppliesManagedUnitAccess() {
        assertThat(LifecycleTaskAccess.covers(actor(new Grant("lifecycle_task.view",SELF,"CUSTOM")),
                "lifecycle_task.view",List.of(new Location(17L,3L)))).isFalse();
        assertThat(LifecycleTaskAccess.selfGrant(actor(new Grant("lifecycle_task.view_self",ORGANIZATION,"CUSTOM")),"view_self")).isFalse();
    }
    @ParameterizedTest
    @CsvSource({"false,false,false","true,false,false","false,true,false","true,true,true"})
    void protectedWritesRequireBothIndependentProtectedGrants(boolean read,boolean write,boolean expected) {
        var actor=actor(new Grant("lifecycle_task.manage",TEAM,"CUSTOM"),new Grant("employee.view",TEAM,"CUSTOM"),
                new Grant("lifecycle.view",TEAM,"CUSTOM"),new Grant(read?"employee.view_protected":"unused",TEAM,"EXTRA"),
                new Grant(write?"employee.update_protected":"unused",TEAM,"EXTRA"));
        assertThat(access.action(actor,target(true,200),"manage")).isEqualTo(expected);
        assertThat(access.action(actor,target(false,100),"manage")).isFalse();
    }
    @Test void assigneeNeedsMatchingAccountAndLinkedEmployee() {
        assertThat(access.assignee(actor(),10,100)).isTrue();
        assertThat(access.assignee(actor(),11,100)).isFalse();
        assertThat(access.assignee(actor(),10,101)).isFalse();
    }
}
