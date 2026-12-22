package com.peoplebase.api;

import org.springframework.jdbc.core.JdbcTemplate;

// Disposable V10 data only. The test caller supplies independent employee accounts and role grants.
record KpiBonusFixture(JdbcTemplate jdbc, long employee, long maker, long approver, long asset) {
    private long id(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    long setup() {
        return setup(java.time.LocalDate.of(2031,1,1));
    }

    long setup(java.time.LocalDate cycleStart) {
        long cycle = id("""
                insert into performance_cycles(code,start_date,scoring_policy_id,rating_policy_id,created_by_id)
                select 'JAN',?::date,s.id,r.id,? from kpi_scoring_policies s cross join kpi_rating_policies r
                returning id
                """, cycleStart,maker);
        long definition = id("""
                insert into kpi_definitions(code,revision_no,name,measurement_unit,scoring_method,aggregation_method,created_by_id)
                values ('QUALITY',1,'Quality','NUMBER','MANUAL','MANUAL',?) returning id
                """, maker);
        long assignment = id("""
                insert into employee_kpi_assignments(employee_id,cycle_id,kpi_code,created_by_id)
                values (?,?,'QUALITY',?) returning id
                """, employee, cycle, maker);
        jdbc.update("""
                insert into kpi_assignment_revisions(assignment_id,revision_no,employee_id,cycle_id,kpi_code,
                    scoring_policy_id,rating_policy_id,cycle_start,cycle_end,definition_id,measurement_unit,
                    scoring_method,weight_pct,effective_date,actor_id,reason)
                select ?,1,?,id,'QUALITY',scoring_policy_id,rating_policy_id,start_date,end_date,?,
                       'NUMBER','MANUAL',100,start_date,?,'Fixture' from performance_cycles where id=?
                """, assignment, employee, definition, maker, cycle);
        jdbc.update("update employee_kpi_assignments set current_revision_no=1 where id=?", assignment);
        long evidence = id("""
                insert into kpi_evidence(assignment_id,assignment_revision_no,employee_id,cycle_id,measurement_unit,
                    scoring_method,source_kind,asset_id,actor_id)
                values (?,1,?,?,'NUMBER','MANUAL','DOCUMENT',?,?) returning id
                """, assignment, employee, cycle, asset, maker);
        jdbc.update("""
                insert into kpi_assessments(assignment_id,assignment_revision_no,employee_id,cycle_id,measurement_unit,
                    scoring_method,reviewed_score,reviewer_id,override_evidence_id,override_reason)
                values (?,1,?,?,'NUMBER','MANUAL',100,?,?,'Scorecard')
                """, assignment, employee, cycle, maker, evidence);
        jdbc.update("insert into performance_reviews(employee_id,cycle_id,created_by_id) values (?,?,?)",
                employee, cycle, maker);
        long policy = id("""
                insert into kpi_bonus_policies(code,revision_no,rating_policy_id,base_bonus_amount,currency,
                    effective_from,approved_by_id,approved_at,reason)
                select 'BONUS',1,rating_policy_id,100000,'VND',start_date,?,now(),'Fixture'
                from performance_cycles where id=? returning id
                """, approver, cycle);
        jdbc.update("""
                insert into kpi_bonus_tiers(policy_id,rating_policy_id,rating,score_span,coefficient)
                select ?,policy_id,rating,score_span,coefficient from kpi_rating_bands where rating='B'
                """, policy);
        return id("insert into kpi_bonus_awards(employee_id,cycle_id) values (?,?) returning id", employee, cycle);
    }

    long lockReview(int version) {
        long review = id("""
                insert into performance_review_versions(review_id,version_no,employee_id,cycle_id,scoring_policy_id,
                    rating_policy_id,cycle_start,cycle_end,final_kpi_score,rating,rating_span,original_reviewer_id,
                    reviewer_id,reviewer_comment,created_by_id,revision_reason)
                select r.id,?,r.employee_id,c.id,c.scoring_policy_id,c.rating_policy_id,c.start_date,c.end_date,
                    100,'B','[100,110)',?,?,'Reviewed',?,'Fixture'
                from performance_reviews r join performance_cycles c on c.id=r.cycle_id where r.employee_id=?
                returning id
                """, version, maker, maker, maker, employee);
        jdbc.update("""
                insert into performance_review_results(review_version_id,assignment_id,assignment_revision_no,
                    assessment_id,employee_id,cycle_id)
                select ?,assignment_id,assignment_revision_no,id,employee_id,cycle_id from kpi_assessments where employee_id=?
                """, review, employee);
        jdbc.update("update performance_review_versions set status='UNDER_MANAGER_REVIEW' where id=?", review);
        jdbc.update("update performance_review_versions set status='PENDING_APPROVAL',submit_decision_id=? where id=?",
                decision(false, review, "SUBMIT", maker, "kpi.review"), review);
        jdbc.update("update performance_review_versions set status='APPROVED',approval_decision_id=? where id=?",
                decision(false, review, "APPROVE", approver, "kpi.approve"), review);
        jdbc.update("update performance_review_versions set status='LOCKED',locked_at=now(),locked_by_id=? where id=?",
                approver, review);
        jdbc.update("update performance_reviews set current_version_no=? where employee_id=?", version, employee);
        return review;
    }

    long propose(long award, long review, int version, String payout) {
        return id("""
                insert into kpi_bonus_proposals(award_id,version_no,employee_id,cycle_id,review_version_id,
                    rating_policy_id,rating,final_kpi_score,cycle_end,bonus_policy_id,tier_id,currency,
                    calculated_amount,proposed_amount,payout_period_code,eligibility_note,created_by_id,
                    revision_reason,idempotency_key)
                select ?,?,v.employee_id,v.cycle_id,v.id,v.rating_policy_id,v.rating,v.final_kpi_score,v.cycle_end,
                    t.policy_id,t.id,'VND',100000,100000,?,'Eligible',?,'Fixture',gen_random_uuid()::text
                from performance_review_versions v join kpi_bonus_tiers t on t.rating=v.rating where v.id=? returning id
                """, award, version, payout, maker, review);
    }

    void submit(long proposal) {
        jdbc.update("update kpi_bonus_proposals set status='PENDING_APPROVAL',submit_decision_id=? where id=?",
                decision(true, proposal, "SUBMIT", maker, "kpi.bonus_create"), proposal);
    }

    long approve(long proposal) {
        return approve(proposal, null);
    }

    long approve(long proposal, java.math.BigDecimal approvedAmount) {
        long approval = decision(true, proposal, "APPROVE", approver, "kpi.bonus_approve");
        jdbc.update("""
                update kpi_bonus_proposals set status='APPROVED',approved_amount=coalesce(?,proposed_amount),
                    approval_decision_id=? where id=?
                """, approvedAmount, approval, proposal);
        jdbc.update("""
                update kpi_bonus_awards a set current_approved_version_no=p.version_no
                from kpi_bonus_proposals p where p.id=? and a.id=p.award_id
                """, proposal);
        return approval;
    }

    private long decision(boolean bonus, long source, String action, long actor, String permission) {
        String table = bonus ? "kpi_bonus_decisions(proposal_id,employee_id,proposer_id"
                : "performance_review_decisions(review_version_id,employee_id,reviewer_id";
        return id("""
                insert into %s,action,actor_id,permission_id,authority_source,authority_scope,
                    role_grant_id,role_id,authorization_snapshot,decided_at,idempotency_key)
                select ?,?,?,?,ar.account_id,p.id,'ROLE','ORGANIZATION',ar.id,ar.role_id,'{}',now(),gen_random_uuid()::text
                from account_roles ar join role_permissions rp on rp.role_id=ar.role_id
                join permissions p on p.id=rp.permission_id where ar.account_id=? and p.code=? returning id
                """.formatted(table), source, employee, maker, action, actor, permission);
    }
}
