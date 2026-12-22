package com.peoplebase.api.organization.dto;

import com.peoplebase.api.common.exception.BusinessRuleException;
import jakarta.validation.constraints.*;
import java.util.Map;

public final class OrganizationCommands {
    private OrganizationCommands() {}
    public record TeamCreate(@NotBlank @Size(max=50) String code, @NotBlank @Size(max=150) String name,
                             @Size(max=2000) String description) {}
    public record TeamUpdate(@Size(max=50) String code, @Positive Long departmentId,
                             @NotBlank @Size(max=150) String name, @Size(max=2000) String description) {}
    public record TeamResponse(Long id, String code, String name, String description, boolean active,
                               Long departmentId, Long version, String revision, boolean canUpdate) {}
    public record Deactivate(@NotBlank @Size(max=2000) String reason, @NotNull @AssertTrue Boolean confirmed) {
        public void validate() {
            if (reason == null || reason.isBlank() || reason.length()>2000)
                throw new BusinessRuleException("A reason of 1–2000 characters is required.",Map.of("reason","Enter a reason."));
            if (!Boolean.TRUE.equals(confirmed)) throw new BusinessRuleException("Confirm the deactivation.",Map.of("confirmed","Confirmation is required."));
        }
    }
    public enum Kind { DEPARTMENT, TEAM, POSITION }
    public record DeactivationCheck(Kind kind, Long id, String name, boolean active, String revision,
            long activeTeams, long currentEmployees, long futureEmployees, long currentManagers, long futureManagers,
            long approvedChanges) {
        @com.fasterxml.jackson.annotation.JsonProperty("allowed")
        public boolean allowed() {return active && activeTeams+currentEmployees+futureEmployees+currentManagers+futureManagers+approvedChanges==0;}
    }
    public record Deactivated(Long id, boolean active, String revision) {}
    public static String requireRevision(String revision) {
        if (revision==null || !revision.matches("\"[0-9a-f]{64}\""))
            throw new BusinessRuleException("A current revision is required. Reload the record before saving.",
                    Map.of("revision","Send the current revision as a quoted If-Match header."));
        return revision;
    }
}
