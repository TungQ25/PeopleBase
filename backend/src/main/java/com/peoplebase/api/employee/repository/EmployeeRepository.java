package com.peoplebase.api.employee.repository;

import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface EmployeeRepository extends JpaRepository<Employee, Long>, JpaSpecificationExecutor<Employee> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Employee e where e.id = :id")
    Optional<Employee> findByIdForUpdate(@Param("id") Long id);

    Optional<Employee> findByEmployeeCodeIgnoreCase(String employeeCode);

    boolean existsByCccdFingerprint(String cccdFingerprint);

    boolean existsByCompanyEmail(String companyEmail);

    @Query(value = "select nextval('employee_code_seq')", nativeQuery = true)
    long nextEmployeeCode();

    @Query("""
            select e from Employee e
            where (:status is null or e.status = :status)
            and (:departmentId is null or exists (
                select a.id from EmployeeAssignment a where a.employee = e and a.department.id = :departmentId
                and a.effectiveFrom <= :date and (a.effectiveTo is null or a.effectiveTo > :date)))
            order by e.firstName, e.lastName, e.id
            """)
    List<Employee> findForDirectory(Long departmentId, EmployeeStatus status, LocalDate date);
}
