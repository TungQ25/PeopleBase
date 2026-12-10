package com.peoplebase.api.attendance.entity;

import com.peoplebase.api.workflow.entity.WorkflowRequest;
import com.peoplebase.api.workflow.enums.WorkflowRequestType;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** V7 persistence facts; SQL owns generated ranges and composite/temporal integrity. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "device_change_requests")
public class DeviceChangeRequest {

    @Id
    @Column(name = "request_id")
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private WorkflowRequest workflowRequest;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", length = 40, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private WorkflowRequestType requestType;

    @Column(name = "target_employee_id", nullable = false)
    private Long targetEmployeeId;

    @Column(name = "old_device_id")
    private Long oldDeviceId;

    @Column(name = "new_device_id", nullable = false)
    private Long newDeviceId;
}
