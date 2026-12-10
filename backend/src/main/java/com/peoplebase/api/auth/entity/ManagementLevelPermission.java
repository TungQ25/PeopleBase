package com.peoplebase.api.auth.entity;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.common.entity.VersionedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "management_level_permissions",
       uniqueConstraints = @UniqueConstraint(columnNames = {"management_level","permission_id"}))
@Getter
@Setter
public class ManagementLevelPermission extends VersionedEntity {
    @Enumerated(EnumType.STRING)
    @Column(name = "management_level", nullable = false, length = 30)
    private ManagementLevel managementLevel;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "permission_id", nullable = false)
    private Permission permission;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DataScopeType scope;
    @Column(nullable = false)
    private boolean mandatory;
}
