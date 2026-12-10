package com.peoplebase.api.performance.repository;

import com.peoplebase.api.performance.entity.*;
import com.peoplebase.api.performance.enums.*;
import java.time.Instant;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** V10 readers preserve exact source keys; no scoring or review workflow is implemented here. */
public interface KPIDefinitionRepository extends JpaRepository<KPIDefinition, Long> {
    Optional<KPIDefinition> findByCodeAndRevisionNo(String code, Integer revisionNo);

    @Query(value = """
            SELECT s.id AS "id",
                s.code AS "code",
                s.revision_no AS "revisionNo",
                s.score_cap_pct AS "scoreCapPct"
            FROM kpi_scoring_policies s WHERE s.id=:id
            """, nativeQuery = true)
    Optional<ScoringPolicy> findScoringPolicy(@Param("id") Long id);

    @Query(value = """
            SELECT s.id AS "id",
                s.code AS "code",
                s.revision_no AS "revisionNo"
            FROM kpi_rating_policies s WHERE s.id=:id
            """, nativeQuery = true)
    Optional<RatingPolicy> findRatingPolicy(@Param("id") Long id);

    @Query(value = """
            SELECT s.policy_id AS "policyId",
                s.rating AS "rating",
                CAST(s.score_span AS text) AS "scoreSpan",
                s.coefficient AS "coefficient"
            FROM kpi_rating_bands s WHERE s.policy_id=:policy ORDER BY lower(s.score_span)
            """, nativeQuery = true)
    List<RatingBand> findRatingBands(@Param("policy") Long policyId);

    interface ScoringPolicy {
        Long getId();
        String getCode();
        Integer getRevisionNo();
        BigDecimal getScoreCapPct();
    }

    interface RatingPolicy {
        Long getId();
        String getCode();
        Integer getRevisionNo();
    }

    interface RatingBand {
        Long getPolicyId();
        String getRating();
        String getScoreSpan();
        BigDecimal getCoefficient();
    }
}
