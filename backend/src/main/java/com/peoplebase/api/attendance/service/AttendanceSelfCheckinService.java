package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.PreviewRequest;
import com.peoplebase.api.attendance.dto.AttendanceCalculationDtos.CalculateRequest;
import com.peoplebase.api.attendance.repository.AttendanceDeviceStore;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.sql.Timestamp;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class AttendanceSelfCheckinService {
 public static final String SELF="attendance.self_checkin",PROTECTED="attendance.self_checkin_protected";
 private final AttendanceDeviceFoundation foundation;
 private final AttendanceDeviceSecurity security;
 private final AttendanceDeviceStore journal;
 private final ScheduledShiftPreviewService preview;
 private final ScheduleSourceCorrectionService corrections;
 private final AttendanceCycleScheduleLock schedules;
 private final WorkCalendarDateLock dates;
 private final ManualAttendanceService employment;
 private final AttendanceCalculationService calculations;
 private final JdbcTemplate jdbc;
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public SelfLog record(@NotNull @Valid Checkin input,String deviceKey,HttpServletRequest request,String username) {
  security.requireReady();String peer=security.peer(request),hash=security.tokenHash(deviceKey),fingerprint=security.fingerprint(peer);
  var actor=foundation.lock(username);var proof=foundation.self(actor,SELF);long employee=actor.employeeId();
  foundation.lockEmployee(employee);corrections.lockEmployeeSources(List.of(employee));var firstTime=foundation.time();
  foundation.staff(actor,employee,firstTime.date(),SELF,PROTECTED);
  var first=preview.project(employee,new PreviewRequest(firstTime.date(),firstTime.date().plusDays(1)),username,SELF,PROTECTED,false,false).days().getFirst();
  if(first.scheduleId()!=null)schedules.lockAll(List.of(first.scheduleId()));dates.lock(firstTime.date());var time=foundation.time();
  if(!time.date().equals(firstTime.date()) || time.settingsId()!=firstTime.settingsId())throw new ConflictException("Ngày/Settings đã đổi khi chờ khóa; thử lại toàn lệnh.");
  var day=preview.project(employee,new PreviewRequest(time.date(),time.date().plusDays(1)),username,SELF,PROTECTED,false,false).days().getFirst();
  if(!Objects.equals(day.scheduleId(),first.scheduleId()) || !Objects.equals(day.sourceCorrectionId(),first.sourceCorrectionId()))throw new ConflictException("Nguồn lịch đã đổi.");
  employment.requireEmployment(employee,day,null);
  if(day.sourceCorrectionId()==null)corrections.guardBaseEvidence(employee,time.date(),time.timezone());
  else corrections.guardConsumers(employee,time.date(),time.timezone());
  boolean device=Boolean.TRUE.equals(jdbc.queryForObject("""
   select exists(select from registered_devices d join attendance_device_credentials c on c.device_id=d.id and c.employee_id=d.employee_id
     where d.id=? and d.employee_id=? and d.status='ACTIVE' and d.active_period @> ?::timestamptz and c.protocol='M04/1' and c.token_hash=?)
   """,Boolean.class,input.deviceId(),employee,Timestamp.from(time.at()),hash));
  if(!device)throw new AttendanceCheckinDeniedException("Thiết bị chưa được kích hoạt, đã bị thu hồi hoặc thông tin xác thực không hợp lệ.");
  var networks=jdbc.queryForList("""
   select n.id from allowed_company_networks n join attendance_network_decisions d on d.network_id=n.id
    join document_assets a on a.id=d.decision_asset_id and a.classification='ATTENDANCE_EVIDENCE' and a.byte_size>0
     and a.uploaded_by_id=d.actor_id and a.uploaded_at<=d.approved_at
   where n.effective_period @> ?::timestamptz and ?::inet <<= n.network order by n.id for share of n
   """,Long.class,Timestamp.from(time.at()),peer);
  if(networks.isEmpty())throw new AttendanceCheckinDeniedException("Kết nối hiện tại không thuộc mạng công ty được phép chấm công.");
  if(networks.size()!=1)throw new ConflictException("Có nhiều cấu hình mạng cùng khớp; cần đối soát cấu hình.");
  var payload=Map.of("employeeId",employee,"deviceId",input.deviceId(),"eventType",input.eventType(),"credentialHash",hash,"peerFingerprint",fingerprint);
  var old=journal.replay(input.requestKey(),actor.accountId(),"SELF_CHECKIN",payload,SelfLog.class);
  if(old.isPresent()){foundation.staff(actor,employee,old.get().workDate(),SELF,PROTECTED);return old.get();}
  long log=jdbc.queryForObject("""
   insert into attendance_logs(employee_id,source,event_type,event_at,actor_id,device_id,network_id,recorded_at,idempotency_key)
   values (?,'SELF_CHECKIN',?,?,?,?,?,?,?) returning id
   """,Long.class,employee,input.eventType().name(),Timestamp.from(time.at()),actor.accountId(),input.deviceId(),networks.getFirst(),Timestamp.from(time.at()),"self:"+input.requestKey());
  jdbc.update("""
   insert into attendance_self_log_receipts(log_id,employee_id,device_id,network_id,event_type,received_at,work_date,organization_settings_id,business_timezone,peer_fingerprint,protocol)
   values (?,?,?,?,?,?,?,?,?,?,'M04/1')
   """,log,employee,input.deviceId(),networks.getFirst(),input.eventType().name(),Timestamp.from(time.at()),time.date(),time.settingsId(),time.timezone(),fingerprint);
  foundation.audit(actor,"ATTENDANCE_SELF_LOG_RECORDED","AttendanceLog",log,"Authenticated employee self check-in",Map.of("workDate",time.date().toString(),
    "deviceId",input.deviceId().toString(),"networkId",networks.getFirst().toString(),"protocol","M04/1","grant",proof.toString()));
  String status,source=day.sourceCorrectionId()==null?"BASE":"CORRECTED",pendingCode=null;
  Long base=null,corrected=null,correction=day.sourceCorrectionId(),pendingIssue=null;
  try {
   var calculated=calculations.calculateForCommand(employee,new CalculateRequest(time.date(),"Authenticated self check-in"),username,SELF,PROTECTED);
   status=calculated.status();source=calculated.sourceType();correction=calculated.sourceCorrectionId();
   if("BASE".equals(source))base=calculated.id();else corrected=calculated.id();
  } catch(AttendanceCalculationNotReadyException notReady) {
   // Preparation-only failure: retain authenticated raw evidence and a blocking source issue.
   status="PENDING_SOURCE";pendingCode=notReady.code();
   pendingIssue=jdbc.queryForObject("""
    insert into attendance_issues(employee_id,log_id,code,blocking,details,created_by_id)
    values (?,?,'ATTENDANCE_CALCULATION_PENDING',true,?,?) returning id
    """,Long.class,employee,log,"SELF_CHECKIN log="+log+"; workDate="+time.date()+"; "+pendingCode+"; "+notReady.getMessage(),actor.accountId());
  }
  jdbc.update("""
   insert into attendance_self_calculation_receipts(log_id,employee_id,work_date,organization_settings_id,business_timezone,status,source_type,
    base_run_id,reconciliation_run_id,correction_id,pending_code,pending_issue_id) values (?,?,?,?,?,?,?,?,?,?,?,?)
   """,log,employee,time.date(),time.settingsId(),time.timezone(),status,source,base,corrected,correction,pendingCode,pendingIssue);
  var result=new SelfLog(log,employee,"SELF_CHECKIN",input.eventType().name(),time.at(),time.date(),status);
  journal.record(input.requestKey(),actor.accountId(),"SELF_CHECKIN",payload,result);return result;
 }
}
