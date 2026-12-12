package com.peoplebase.api.organization.repository;

import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.organization.entity.OrganizationSettings;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** The exclusion constraint includes drafts. Serialize the empty-directory case too. */
@Repository
@RequiredArgsConstructor
public class OrganizationSettingsRepository {
    private final EntityManager em;
    private final JdbcTemplate jdbc;

    public void lockDirectory() {
        jdbc.execute("LOCK TABLE organization_settings IN SHARE ROW EXCLUSIVE MODE");
    }

    public List<OrganizationSettings> revisions() {
        return em.createQuery("select s from OrganizationSettings s order by s.revision desc",
                OrganizationSettings.class).getResultList();
    }

    public Optional<OrganizationSettings> find(int revision) {
        return em.createQuery("select s from OrganizationSettings s where s.revision = :revision",
                OrganizationSettings.class).setParameter("revision", revision).getResultList().stream().findFirst();
    }

    public void lockAndRefresh(OrganizationSettings row) {
        em.refresh(row, LockModeType.PESSIMISTIC_WRITE);
    }

    public String token() {
        // Includes draft edits, approvals, closure and even writes outside this API.
        return jdbc.queryForObject("""
                SELECT encode(sha256(convert_to(coalesce(jsonb_agg(to_jsonb(s) ORDER BY revision)::text, '[]'),
                    'UTF8')), 'hex') FROM organization_settings s
                """, String.class);
    }

    public int maxRevision() {
        return jdbc.queryForObject("SELECT coalesce(max(revision),0) FROM organization_settings", Integer.class);
    }

    public boolean knownZone(String name) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT FROM pg_catalog.pg_timezone_names WHERE name=?)", Boolean.class, name));
    }

    public boolean overlaps(OrganizationSettings row) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT FROM organization_settings
                    WHERE revision <> ? AND effective_period && daterange(?, ?, '[)'))
                """, Boolean.class, row.getRevision(), row.getEffectiveFrom(), row.getEffectiveTo()));
    }

    public boolean hasPredecessor(LocalDate boundary) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT FROM organization_settings WHERE approved_at IS NOT NULL AND effective_to=?)
                """, Boolean.class, boundary));
    }

    // V18/V23/V32 cover shift and manual work_day via temporal FKs. Other consumers
    // pin a specific source day, not the full lifetime of a cycle or a Leave period.
    public boolean losesCoverage(long id, LocalDate boundary) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT FROM scheduled_shifts WHERE organization_settings_id=? AND work_date>=?)
                    OR EXISTS(SELECT FROM attendance_cycles WHERE organization_settings_id=? AND effective_from>=?)
                    OR EXISTS(SELECT FROM overtime_request_details WHERE settings_id=? AND work_date>=?)
                    OR EXISTS(SELECT FROM leave_requests r JOIN workflow_requests w ON w.id=r.request_id
                        WHERE r.registration_settings_id=? AND (w.submitted_at AT TIME ZONE r.registration_timezone)::date>=?)
                """, Boolean.class, id, boundary, id, boundary, id, boundary, id, boundary));
    }

    public void store(OrganizationSettings row) {
        if (row.getId() == null) em.persist(row);
        em.flush();
        em.refresh(row);
    }

    public void append(AuditLog audit) {
        em.persist(audit);
        em.flush();
    }
}
