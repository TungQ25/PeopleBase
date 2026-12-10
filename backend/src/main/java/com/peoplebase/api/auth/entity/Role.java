package com.peoplebase.api.auth.entity;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.common.entity.VersionedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "roles")
@Getter
@Setter
public class Role extends VersionedEntity {
    @Column(nullable = false, length = 50, unique = true, updatable = false)
    private String code;
    @Column(nullable = false, length = 150)
    private String name;
    @Column(length = 2000)
    private String description;
    @Enumerated(EnumType.STRING)
    @Column(name = "default_scope", nullable = false, length = 20)
    private DataScopeType defaultScope;
    @Column(nullable = false)
    private boolean active = true;
}
