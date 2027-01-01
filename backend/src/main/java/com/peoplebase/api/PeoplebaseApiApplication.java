package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.organization.repository.DepartmentRepository;
import com.peoplebase.api.attendance.repository.AttendanceResultRepository;
import com.peoplebase.api.contract.repository.ContractRepository;
import com.peoplebase.api.leave.repository.LeaveRequestRepository;
import com.peoplebase.api.overtime.repository.OvertimeRequestRepository;
import com.peoplebase.api.performance.repository.PerformanceReviewRepository;
import com.peoplebase.api.payroll.repository.PayrollCoreRepository;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

// The runtime registers the modules whose migrations are in the active Flyway baseline.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class, scanBasePackages = {
        "com.peoplebase.api.auth", "com.peoplebase.api.audit", "com.peoplebase.api.common", "com.peoplebase.api.config",
        "com.peoplebase.api.employee", "com.peoplebase.api.organization", "com.peoplebase.api.contract",
        "com.peoplebase.api.attendance", "com.peoplebase.api.leave", "com.peoplebase.api.overtime",
        "com.peoplebase.api.payroll", "com.peoplebase.api.reports", "com.peoplebase.api.worktasks",
        "com.peoplebase.api.performance"
})
@EnableJpaRepositories(basePackageClasses = {
        UserAccountRepository.class, EmployeeRepository.class, DepartmentRepository.class,
        AttendanceResultRepository.class, ContractRepository.class, LeaveRequestRepository.class,
        OvertimeRequestRepository.class, PerformanceReviewRepository.class, PayrollCoreRepository.class
})
public class PeoplebaseApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(PeoplebaseApiApplication.class, args);
    }

}
