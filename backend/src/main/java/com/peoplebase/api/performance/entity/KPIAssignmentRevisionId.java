package com.peoplebase.api.performance.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.io.Serializable;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
@Embeddable
public class KPIAssignmentRevisionId implements Serializable {
    @Column(name = "assignment_id")
    private Long assignmentId;

    @Column(name = "revision_no")
    private Integer revisionNo;
}
