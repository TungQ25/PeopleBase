package com.peoplebase.api.attendance.entity;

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
@Table(name = "attendance_log_revisions")
public class AttendanceLogRevision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "log_id", nullable = false)
    private Long logId;

    @Enumerated(EnumType.STRING)
    @Column(name = "log_source", length = 12, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private AttendanceLog.Source logSource;

    @Column(name = "revision_no", nullable = false)
    private Integer revisionNo;

    @Column(name = "previous_revision_no", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Integer previousRevisionNo;

    @Column(name = "event_at", nullable = false)
    private Instant eventAt;

    @Column(name = "is_voided", nullable = false)
    private Boolean isVoided;

    @Column(name = "usable_revision_id", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Long usableRevisionId;

    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    @Column(name = "reason", nullable = false, length = 2000)
    private String reason;

    @Column(name = "evidence_asset_id")
    private Long evidenceAssetId;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "recorded_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant recordedAt;
}
