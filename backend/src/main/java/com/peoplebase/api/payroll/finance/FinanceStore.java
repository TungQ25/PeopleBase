package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.ResourceNotFoundException;
import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

/** Dev1 Settlement persistence. Core/Source/Handover reads only; no capture, posting or Payroll rewrite. */
@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
class FinanceStore {
    final JdbcTemplate jdbc;
    final ObjectMapper json;
    public JdbcTemplate jdbc(){return jdbc;}
    public ObjectMapper json(){return json;}
    List<Map<String,Object>> rows(String query,Object...args){
        return jdbc.queryForList(query,args).stream().map(row->{var out=new LinkedHashMap<String,Object>();row.forEach((k,v)->out.put(k,normalize(v)));return (Map<String,Object>)out;}).toList();
    }
    private Object normalize(Object value){
        if(value instanceof BigDecimal n)return n.toPlainString();
        if(value instanceof Long id)return id.toString();
        if(value instanceof Timestamp t)return t.toInstant().toString();
        if(value instanceof java.sql.Date d)return d.toLocalDate().toString();
        if(value instanceof byte[] bytes)return HexFormat.of().formatHex(bytes);
        return value; // PostgreSQL-specific range/JSON columns are explicitly selected as text.
    }
    Map<String,Object> one(String query,Object...args){return rows(query,args).stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Không tìm thấy nguồn tài chính được yêu cầu."));}
    Map<String,Object> optional(String query,Object...args){return rows(query,args).stream().findFirst().orElse(null);}
    long number(Map<String,Object> row,String key){return Long.parseLong(row.get(key).toString());}
    BigDecimal money(Map<String,Object> row,String key){return row.get(key)==null?null:new BigDecimal(row.get(key).toString());}
    LocalDate day(Map<String,Object> row,String key){return LocalDate.parse((String)row.get(key));}
    Instant instant(Map<String,Object> row,String key){return Instant.parse((String)row.get(key));}
    FinanceSoD.Actor actor(long id){
        var row=optional("select id,employee_id,account_type,status from user_accounts where id=? for share",id);
        return row==null?null:new FinanceSoD.Actor(number(row,"id"),row.get("employee_id")==null?null:number(row,"employee_id"),
            (String)row.get("account_type"),(String)row.get("status"));
    }
    Map<String,Object> slip(long id,boolean lock){
        return one("""
            select s.id,s.run_id,s.period_id,s.snapshot_id,s.employee_id,s.gross_amount,s.deduction_amount,s.net_amount,s.original_due_date,
                p.code as period_code,p.start_date,p.end_date,p.status as period_status,p.selected_run_id,
                r.version_no as run_version,r.status as run_status,r.approved_by_id as run_approved_by_id,r.approved_at as run_approved_at,
                r.workflow_version,r.content_revision as run_content_revision,x.version_no as snapshot_version,x.sealed,
                x.content_revision as snapshot_content_revision,
                exists(select 1 from payroll_calculation_receipts c where c.run_id=r.id) as complete,
                e.employee_code,concat(e.first_name,' ',e.last_name) as employee_name
            from payroll_payslips s join payroll_runs r on r.id=s.run_id and r.snapshot_id=s.snapshot_id
                join payroll_periods p on p.id=s.period_id join payroll_source_snapshots x on x.id=s.snapshot_id
                join employees e on e.id=s.employee_id
            where s.id=?
            """+(lock?" for update of s":""),id);
    }
    List<Map<String,Object>> selected(Long period){
        return rows("""
            select s.id from payroll_payslips s join payroll_periods p on p.id=s.period_id and p.selected_run_id=s.run_id
                join payroll_runs r on r.id=s.run_id and r.status='APPROVED'
            where (?::bigint is null or s.period_id=?) order by s.id desc
            """,period,period).stream().map(r->slip(number(r,"id"),false)).toList();
    }
    List<Map<String,Object>> periods(){return rows("select id,code,start_date,end_date,payout_target_date,status,selected_run_id from payroll_periods order by start_date desc,id desc");}
    Map<String,Object> period(long id,boolean lock){return one("select id,code,start_date,end_date,payout_target_date,status,selected_run_id from payroll_periods where id=?"+(lock?" for update":""),id);}
    List<Map<String,Object>> instructions(long slip){return rows("select * from payroll_payment_instructions where payslip_id=? order by version_no",slip);}
    Map<String,Object> instruction(long id){return one("select * from payroll_payment_instructions where id=?",id);}
    List<Map<String,Object>> payments(long slip){return rows("select * from payroll_payment_records where payslip_id=? order by recorded_at,id",slip);}
    Map<String,Object> payment(long id){return one("select * from payroll_payment_records where id=?",id);}
    List<Map<String,Object>> ledger(long slip){return rows("select * from payroll_payment_reconciliations where payslip_id=? order by entry_no",slip);}
    List<Map<String,Object>> exceptions(long slip){return rows("select * from payroll_close_exceptions where payslip_id=? order by version_no",slip);}
    Map<String,Object> exception(long id,boolean lock){return one("select * from payroll_close_exceptions where id=?"+(lock?" for update":""),id);}
    boolean exceptionDecided(long proposal,long slip){return Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from audit_logs where entity_type='PayrollFinance' and entity_id=?
          and action in ('PAYROLL_FINANCE_EXCEPTION_APPROVE','PAYROLL_FINANCE_EXCEPTION_REJECT')
          and jsonb_exists(after_data->'trail'->'relatedRecordIds',cast(? as text)))
        """,Boolean.class,slip,Long.toString(proposal)));}
    Map<String,Object> outstanding(long slip){return optional("select * from payroll_outstanding_salaries where payslip_id=?",slip);}
    List<Map<String,Object>> items(long slip){return rows("select id,component_code,direction,amount,source_reference_id,source_kind,snapshot_id from payroll_items where payslip_id=? order by id",slip);}
    Map<String,Object> source(long id){return one("select id,snapshot_id,period_id,employee_id,source_kind,source_identity from payroll_source_references where id=?",id);}
    Map<String,Object> handover(long id){return one("select id,request_key,period_id,reconciliation_id,actor_id,payload::text as payload,packet::text as packet from payroll_finance_handovers where id=?",id);}
    List<Map<String,Object>> handovers(long slip){return rows("select id,packet::text as packet from payroll_finance_handovers where (packet->>'payslipId')::bigint=? order by id",slip);}
    List<Map<String,Object>> adjustments(long employee,Long period){return rows("select * from payroll_adjustments where employee_id=? and (?::bigint is null or origin_period_id=? or target_period_id=?) order by id desc",employee,period,period,period);}
    Map<String,Object> adjustment(long id,boolean lock){return one("select * from payroll_adjustments where id=?"+(lock?" for update":""),id);}
    Map<String,Object> currentDocument(long slip){return optional("""
            select d.payslip_id,d.revision_no,d.operation,d.artifact_asset_id,d.template_version,d.recorded_at,lower(a.sha256) as sha256,a.byte_size
            from payroll_payslip_document_events d left join document_assets a on a.id=d.artifact_asset_id
            where d.payslip_id=? order by d.revision_no desc limit 1
            """,slip);}
    List<Map<String,Object>> events(String entity,long id){return rows("select id,action,actor_id,actor_username,reason,occurred_at at time zone 'UTC' as occurred_at,before_data::text as before_data,after_data::text as after_data from audit_logs where entity_type=? and entity_id=? order by id",entity,id);}
    long cursor(String entity,long id){return jdbc.queryForObject("select coalesce(max(id),0) from audit_logs where entity_type=? and entity_id=?",Long.class,entity,id);}
}
