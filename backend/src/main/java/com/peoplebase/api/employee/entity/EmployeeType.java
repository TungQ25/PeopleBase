package com.peoplebase.api.employee.entity;

import com.peoplebase.api.common.entity.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;

@Entity
@Table(name = "employee_types")
@Getter
public class EmployeeType extends VersionedEntity {

    @Column(nullable = false, length = 30, unique = true)
    private String code;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(name = "auto_create_account", nullable = false)
    private boolean autoCreateAccount;

    @Column(nullable = false)
    private boolean active;
}
