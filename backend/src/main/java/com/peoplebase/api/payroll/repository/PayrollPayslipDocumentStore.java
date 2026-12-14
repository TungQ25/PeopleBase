package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.*;
import com.peoplebase.api.payroll.service.PayrollPayslipArchive.Stored;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class PayrollPayslipDocumentStore {
    private final JdbcTemplate jdbc;
    public List<Document> history(long payslip,Integer revision,Integer before,int limit) {
        return jdbc.query("""
                select payslip_id,revision_no,operation,template_version,recorded_at,actor_id from payroll_payslip_document_events
                where payslip_id=? and (?::int is null or revision_no=?) and (?::int is null or revision_no<?)
                order by revision_no desc limit ?
                """,(rs,n)->new Document(rs.getLong(1),rs.getInt(2),rs.getString(3),rs.getString(4),rs.getTimestamp(5).toInstant(),rs.getLong(6)),
                payslip,revision,revision,before,before,limit);
    }
    public Document latest(long payslip) { return history(payslip,null,null,1).stream().findFirst().orElse(null); }
    public void append(Version v,int revision,Operation operation,Stored file,long actor,String reason) {
        Long asset=file==null?null:jdbc.queryForObject("""
                insert into document_assets(storage_key,sha256,content_type,byte_size,classification,uploaded_by_id,uploaded_at)
                values (?,?,'text/html; charset=utf-8',?,'PAYSLIP',?,clock_timestamp()) returning id
                """,Long.class,file.key(),file.sha256(),file.byteSize(),actor);
        if(revision==1) jdbc.update("""
                insert into payroll_payslip_publications(payslip_id,run_id,period_id,employee_id,published_by_id,published_at,artifact_asset_id)
                values (?,?,?,?,?,clock_timestamp(),?)
                """,v.payslipId(),v.runId(),v.periodId(),v.employeeId(),actor,asset);
        jdbc.update("""
                insert into payroll_payslip_document_events(payslip_id,run_id,period_id,employee_id,revision_no,operation,
                    artifact_asset_id,template_version,actor_id,reason) values (?,?,?,?,?,?,?,'M03/1',?,?)
                """,v.payslipId(),v.runId(),v.periodId(),v.employeeId(),revision,operation.name(),asset,actor,reason);
    }
    public Stored asset(long payslip,int revision) {
        return jdbc.query("""
                select a.storage_key,a.sha256,a.byte_size from payroll_payslip_document_events d join document_assets a on a.id=d.artifact_asset_id
                where d.payslip_id=? and d.revision_no=? and d.operation<>'WITHDRAW' and a.classification='PAYSLIP'
                    and a.content_type='text/html; charset=utf-8'
                """,(rs,n)->new Stored(rs.getString(1),rs.getString(2),rs.getLong(3)),payslip,revision).stream().findFirst()
                .orElseThrow(()->new ResourceNotFoundException("Không tìm thấy tài liệu phiếu lương đã phát hành."));
    }
}
