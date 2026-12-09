package com.peoplebase.api;

import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.organization.entity.Department;
import com.peoplebase.api.organization.repository.DepartmentRepository;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

// The runtime registers the modules whose migrations are in the active Flyway baseline.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class, scanBasePackages = {
        "com.peoplebase.api.auth", "com.peoplebase.api.audit", "com.peoplebase.api.common", "com.peoplebase.api.config",
        "com.peoplebase.api.employee", "com.peoplebase.api.organization"
})
@EntityScan(basePackageClasses = {UserAccount.class, AuditLog.class, Employee.class, Department.class})
@EnableJpaRepositories(basePackageClasses = {UserAccountRepository.class, EmployeeRepository.class, DepartmentRepository.class})
public class PeoplebaseApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(PeoplebaseApiApplication.class, args);
    }

}
