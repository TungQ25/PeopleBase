package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.Grant;
import com.peoplebase.api.employee.dto.PersonnelChange.Proposal;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static com.peoplebase.api.auth.enums.DataScopeType.*;
import static com.peoplebase.api.employee.service.PersonnelApplicationPolicy.*;
import static com.peoplebase.api.employee.service.PersonnelApplicationPolicy.Problem.*;
import static com.peoplebase.api.organization.enums.ManagementLevel.*;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class PersonnelApplicationPolicyTests {
    private static final LocalDate DAY=LocalDate.of(2026,12,17);

    private Access member(DataScopeType scope,List<String> roles) {
        return new Access(1L,2L,false,DAY,DEPARTMENT_MANAGER,null,3L,null,roles,
                List.of(new Grant(APPLY,scope,"TEST"),new Grant("lifecycle.view",ORGANIZATION,"READ")));
    }

    @Test void actualHeadWithBindingAndOrganizationGrantCanApply() {
        var actor=member(ORGANIZATION,List.of("HR_MANAGER"));
        assertThat(authority(actor,2L)).isTrue();
        assertThat(canEndHead(actor)).isFalse();
    }

    @Test void organizationReadDoesNotExtendDepartmentApply() {
        assertThat(authority(member(DEPARTMENT,List.of("HR_MANAGER")),2L)).isFalse();
    }

    @Test void roleAloneDoesNotEstablishAppointment() {
        assertThat(authority(member(ORGANIZATION,List.of("HR_MANAGER")),3L)).isFalse();
    }

    @Test void headWithoutEffectiveHrGrantCannotApply() {
        assertThat(authority(member(ORGANIZATION,List.of("HR_SPECIALIST")),2L)).isFalse();
    }

    @Test void ownerNeedsActiveApplyPermission() {
        var owner=new Access(1L,null,true,DAY,null,null,null,null,List.of(),List.of());
        assertThat(authority(owner,null)).isFalse();
    }

    @Test void nonemptySourceCanCloseToday() {
        assertThat(boundary(DAY,DAY,true,DAY.minusDays(1))).isNull();
    }

    @Test void sameDaySourceRequiresRecovery() {
        assertThat(boundary(DAY,DAY,true,DAY)).isEqualTo(SAME_DAY);
        assertThat(SAME_DAY.permanent()).isTrue();
    }

    @Test void expiredPlanCannotBeRetried() {
        assertThat(boundary(DAY,DAY.minusDays(1),true,DAY.minusDays(2))).isEqualTo(DATE_PASSED);
    }

    @Test void replacedSourceIsPermanentButInactiveDestinationIsNot() {
        assertThat(boundary(DAY,DAY,false,DAY.minusDays(2))).isEqualTo(SOURCE_CHANGED);
        assertThat(SOURCE_CHANGED.permanent()).isTrue();
        assertThat(DESTINATION_INACTIVE.permanent()).isFalse();
    }

    @Test void officeMustStillMatchBothLevelAndUnit() {
        var term=new Term(10L,3L,null,DEPARTMENT_MANAGER,DAY.minusDays(1),null,false,true);
        assertThat(term.compatible(new Proposal(3L,"A",5L,"X","P",DEPARTMENT_MANAGER))).isTrue();
        assertThat(term.compatible(new Proposal(3L,"A",5L,"X","P",TEAM_MANAGER))).isFalse();
        assertThat(term.compatible(new Proposal(8L,"B",6L,"Y","P",DEPARTMENT_MANAGER))).isFalse();
    }
}
