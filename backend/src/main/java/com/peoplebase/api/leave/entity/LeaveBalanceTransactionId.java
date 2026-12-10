package com.peoplebase.api.leave.entity;

import jakarta.persistence.*;
import java.io.Serializable;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
@Embeddable
public class LeaveBalanceTransactionId implements Serializable {
    @Column(name = "entitlement_id", nullable = false)
    private Long entitlementId;

    @Column(name = "entry_no", nullable = false)
    private Long entryNo;
}
