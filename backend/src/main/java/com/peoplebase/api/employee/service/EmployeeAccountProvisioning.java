package com.peoplebase.api.employee.service;

import com.peoplebase.api.employee.entity.Employee;

public interface EmployeeAccountProvisioning {

    Long provision(Employee employee, String actorUsername);

    EmployeeAccountSummary findForEmployee(Long employeeId);

    void disableForEmployee(Long employeeId);

    void revokeEmailTokens(Long employeeId);
}
