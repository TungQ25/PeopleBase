package com.peoplebase.api.auth.repository;

import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.List;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long>, JpaSpecificationExecutor<UserAccount> {
    Optional<UserAccount> findByUsernameIgnoreCase(String username);
    Optional<UserAccount> findByEmployeeId(Long employeeId);
    boolean existsByAccountType(AccountType accountType);

    @Override
    @EntityGraph(attributePaths = "employee")
    List<UserAccount> findAll(Specification<UserAccount> spec, Sort sort);

    @Override
    @EntityGraph(attributePaths = "employee")
    Page<UserAccount> findAll(Specification<UserAccount> spec, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from UserAccount a where a.id = :id")
    Optional<UserAccount> lockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from UserAccount a where a.employee.id = :employeeId")
    Optional<UserAccount> findByEmployeeIdForUpdate(Long employeeId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from UserAccount a where a.accountType = :type")
    Optional<UserAccount> lockByType(AccountType type);
}
