package com.peoplebase.api.organization.dto;

import java.time.LocalDate;
import java.util.List;

public final class OrganizationStructure {
    private OrganizationStructure() {}
    public record Manager(String state, Long employeeId, String name) {}
    public record Office(Manager manager, Long appointmentId, LocalDate effectiveFrom, LocalDate effectiveTo) {}
    public record Leadership(LocalDate date, Office ceo, Long hrDepartmentId, Office hrHead) {}
    public record EmployeePreview(Long id, String code, String name, String position, String managementLevel, String status) {}
    public record TeamView(Long id, String code, String name, String description, boolean active, Long departmentId,
                           Long version, Manager manager, Long employeeCount, String revision, boolean canUpdate) {}
    public record DepartmentEntry(DepartmentResponse department, Manager manager, Long employeeCount, int teamCount) {}
    public record DepartmentDetail(DepartmentResponse department, LocalDate asOf, Manager manager,
                                   Long employeeCount, List<TeamView> teams, List<EmployeePreview> employees, boolean canCreateTeam) {}
    public record TeamDetail(TeamView team, LocalDate asOf, List<EmployeePreview> employees) {}
}
