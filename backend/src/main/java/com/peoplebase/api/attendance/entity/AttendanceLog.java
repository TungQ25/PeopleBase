package com.peoplebase.api.attendance.entity;

import com.peoplebase.api.attendance.enums.*;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

/** V7 persistence facts; SQL owns generated ranges and composite/temporal integrity. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "attendance_logs")
public class AttendanceLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 12)
    private Source source;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 10)
    private AttendanceEventType eventType;

    @Column(name = "event_at", nullable = false)
    private Instant eventAt;

    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    @Column(name = "self_employee_id", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Long selfEmployeeId;

    @Column(name = "device_id")
    private Long deviceId;

    @Column(name = "network_id")
    private Long networkId;

    @Column(name = "missing_request_id")
    private Long missingRequestId;

    @Column(name = "evidence_asset_id")
    private Long evidenceAssetId;

    @Column(name = "reason", length = 2000)
    private String reason;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "recorded_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant recordedAt;

    @Column(name = "idempotency_key", nullable = false, length = 150)
    private String idempotencyKey;

    public enum Source { SELF_CHECKIN, MANUAL }
}
