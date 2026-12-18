package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.*;
import com.peoplebase.api.attendance.repository.AttendanceDeviceStore;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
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
@Transactional(isolation=Isolation.READ_COMMITTED)
public class AttendanceDeviceChangeService {
 private final AttendanceDeviceFoundation foundation;
 private final AttendanceDeviceStore store;
 private final JdbcTemplate jdbc;
 private final tools.jackson.databind.ObjectMapper json;
 private static final String CREATE="attendance.create_device_change";
 static final String APPROVE="attendance.approve_device_change",PROTECTED="attendance.approve_device_change_protected";
 public Change draft(@NotNull @Valid ChangeDraft input,String username) {
  var actor=foundation.lock(username);var proof=foundation.self(actor,CREATE);foundation.lockEmployee(actor.employeeId());
  var time=foundation.time();foundation.staff(actor,actor.employeeId(),time.date(),CREATE,"attendance.create_device_change_protected");
  var replay=store.replay(input.requestKey(),actor.accountId(),"DEVICE_CHANGE_DRAFT",input,Change.class);
  if(replay.isPresent()){foundation.staff(actor,actor.employeeId(),resourceDate(replay.get().id()),CREATE,"attendance.create_device_change_protected");return replay.get();}
  if(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from workflow_requests where request_type='DEVICE_CHANGE' and target_employee_id=? and status in ('DRAFT','PENDING'))",Boolean.class,actor.employeeId())))
   throw new ConflictException("Đã có yêu cầu đổi thiết bị chưa kết thúc; cần xử lý trước.");
  requirePending(actor.employeeId(),input.newDeviceId());Long old=active(actor.employeeId());
  long request=jdbc.queryForObject("""
   insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason,updated_by_id)
   values (?,'DEVICE_CHANGE',?,?,?,?) returning id
   """,Long.class,"DC-"+input.requestKey(),actor.accountId(),actor.employeeId(),input.reason().strip(),actor.accountId());
  jdbc.update("insert into device_change_requests(request_id,target_employee_id,old_device_id,new_device_id) values (?,?,?,?)",request,actor.employeeId(),old,input.newDeviceId());
  jdbc.update("insert into attendance_device_change_receipts(request_id,business_date,created_by_id) values (?,?,?)",request,time.date(),actor.accountId());
  foundation.audit(actor,"DEVICE_CHANGE_DRAFT","DeviceChangeRequest",request,input.reason().strip(),Map.of("grant",proof.toString(),"employeeId",actor.employeeId().toString()));
  var result=read(request);store.record(input.requestKey(),actor.accountId(),"DEVICE_CHANGE_DRAFT",input,result);return result;
 }
 public Change act(@Positive long id,@NotNull @Valid ChangeCommand input,String username) {
  var actor=foundation.lock(username);var initial=read(id);foundation.lockEmployee(initial.employeeId());
  jdbc.queryForObject("select id from workflow_requests where id=? for update",Long.class,id);var request=read(id);var time=foundation.time();
  var resourceDate=jdbc.queryForObject("select business_date from attendance_device_change_receipts where request_id=?",java.time.LocalDate.class,id);
  boolean own=input.action()==ChangeAction.SUBMIT || input.action()==ChangeAction.CANCEL;
  com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof proof;
  if(own) {
   if(request.requesterId()!=actor.accountId() || !Objects.equals(actor.employeeId(),request.employeeId())) throw AuthorizationService.denied();
   proof=foundation.self(actor,CREATE);
   foundation.staff(actor,request.employeeId(),resourceDate,CREATE,"attendance.create_device_change_protected");
  }else {
   if(request.requesterId()==actor.accountId() || Objects.equals(actor.employeeId(),request.employeeId())) throw AuthorizationService.denied();
   proof=foundation.staff(actor,request.employeeId(),resourceDate,APPROVE,"attendance.approve_device_change_protected");
  }
  var payload=Map.of("requestId",id,"input",input);String op="DEVICE_CHANGE_"+input.action();
  var replay=store.replay(input.requestKey(),actor.accountId(),op,payload,Change.class);if(replay.isPresent())return replay.get();
  if(request.version()!=input.expectedVersion()) throw new ConflictException("Phiên bản yêu cầu đã đổi.");
  var at=Timestamp.from(time.at());
  if(input.action()==ChangeAction.SUBMIT) {
   if(!request.status().equals("DRAFT"))throw stale(); requireSources(request);
   jdbc.update("""
    insert into approval_tasks(request_id,step_no,step_code,required_permission_id,routing_business_date,status)
    select ?,1,'DEVICE_CHANGE',id,?,'PENDING' from permissions where code=? and active
    """,id,time.date(),APPROVE);
   jdbc.update("""
    update workflow_requests set status='PENDING',current_step_no=1,submitted_at=?,routing_snapshot='{"schemaVersion":1,"type":"DEVICE_CHANGE","steps":1}'::jsonb,
      updated_by_id=?,updated_at=?,version=version+1 where id=?
    """,at,actor.accountId(),at,id);
  }else if(input.action()==ChangeAction.CANCEL) {
   if(!Set.of("DRAFT","PENDING").contains(request.status()))throw stale();
   jdbc.update("update approval_tasks set status='CANCELLED',completed_at=?,updated_at=?,updated_by_id=?,version=version+1 where request_id=? and status='PENDING'",at,at,actor.accountId(),id);
   jdbc.update("update workflow_requests set status='CANCELLED',cancelled_at=?,cancellation_reason=?,current_step_no=null,updated_at=?,updated_by_id=?,version=version+1 where id=?",at,input.reason().strip(),at,actor.accountId(),id);
  }else {
   if(!request.status().equals("PENDING"))throw stale();boolean approve=input.action()==ChangeAction.APPROVE;
   if(approve)requireSources(request);
   var task=jdbc.queryForList("select id,required_permission_id from approval_tasks where request_id=? and step_no=1 and step_code='DEVICE_CHANGE' and status='PENDING' for update",id);
   if(task.size()!=1)throw stale();long taskId=((Number)task.getFirst().get("id")).longValue();long permission=((Number)task.getFirst().get("required_permission_id")).longValue();
   String status=approve?"APPROVED":"REJECTED";
   jdbc.update("update approval_tasks set status=?,assigned_to_id=?,assigned_at=coalesce(assigned_at,?),completed_at=?,updated_at=?,updated_by_id=?,version=version+1 where id=?",status,actor.accountId(),at,at,at,actor.accountId(),taskId);
   Long protectedId=foundation.protectedPermission(actor,request.employeeId(),resourceDate,"attendance.approve_device_change_protected");
   long decision=jdbc.queryForObject("""
    insert into approval_decisions(task_id,request_id,requester_id,request_type,target_employee_id,actor_id,actor_employee_id,decision,
      decided_at,business_date,reason,idempotency_key,permission_id,protected_permission_id,authority_source,authority_scope,
      role_grant_id,role_id,level_assignment_id,management_level,authorization_snapshot)
    values (?,?,?,'DEVICE_CHANGE',?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb) returning id
    """,Long.class,taskId,id,request.requesterId(),request.employeeId(),actor.accountId(),actor.employeeId(),approve?"APPROVE":"REJECT",at,time.date(),input.reason().strip(),
     "dc:"+input.requestKey(),permission,protectedId,proof.source(),proof.scope(),proof.grantId(),proof.roleId(),proof.assignmentId(),proof.level(),
     json.writeValueAsString(Map.of("schemaVersion",1,"grant",proof,"employeeId",request.employeeId(),"resourceDate",resourceDate)));
   jdbc.update("update workflow_requests set status=?,decided_at=?,current_step_no=null,updated_at=?,updated_by_id=?,version=version+1 where id=?",status,at,at,actor.accountId(),id);
   if(approve) {
    if(request.oldDeviceId()!=null) {
     jdbc.update("update registered_devices set status='REVOKED',revoked_at=? where id=?",at,request.oldDeviceId());
     store.event(request.oldDeviceId(),"REVOKE",actor.accountId(),time,input.reason().strip());
    }
    jdbc.update("update registered_devices set status='ACTIVE',activated_at=? where id=?",at,request.newDeviceId());
    store.event(request.newDeviceId(),"ACTIVATE",actor.accountId(),time,input.reason().strip());
    jdbc.update("insert into attendance_device_change_applications(request_id,decision_id,old_device_id,new_device_id,applied_at) values (?,?,?,?,?)",id,decision,request.oldDeviceId(),request.newDeviceId(),at);
   }
  }
  foundation.audit(actor,op,"DeviceChangeRequest",id,input.reason().strip(),Map.of("employeeId",Long.toString(request.employeeId()),"grant",proof.toString(),"expectedVersion",Long.toString(request.version())));
  var result=read(id);store.record(input.requestKey(),actor.accountId(),op,payload,result);return result;
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public Change detail(@Positive long id,String username) {
  var actor=foundation.actor(username);var result=read(id);
  if(Objects.equals(actor.employeeId(),result.employeeId())){foundation.self(actor,CREATE);foundation.staff(actor,result.employeeId(),resourceDate(id),CREATE,"attendance.create_device_change_protected");}
  else foundation.staff(actor,result.employeeId(),resourceDate(id),APPROVE,"attendance.approve_device_change_protected");return result;
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public ChangeReview review(@Positive long id, String username) {
  var actor = foundation.actor(username).withoutSelfGrants();
  var request = read(id);
  foundation.staff(actor, request.employeeId(), resourceDate(id), APPROVE, PROTECTED);
  var actions = new ArrayList<ChangeAction>();
  String blocker = null;
  if ("PENDING".equals(request.status()) && request.requesterId()!=actor.accountId()
      && !Objects.equals(actor.employeeId(),request.employeeId()) && Boolean.TRUE.equals(jdbc.queryForObject("""
      select count(*)=1 from approval_tasks where request_id=? and step_no=1 and step_code='DEVICE_CHANGE' and status='PENDING'
      """,Boolean.class,id))) {
   actions.add(ChangeAction.REJECT);
   try { requireSources(request); actions.add(ChangeAction.APPROVE); }
   catch (ConflictException unavailable) { blocker=unavailable.getMessage(); }
  }
  String approvalBlocker = blocker;
  return jdbc.queryForObject("""
      select w.reason,coalesce(w.cancellation_reason,d.reason) decision_reason,d.actor_id,a.applied_at
      from workflow_requests w
      left join approval_decisions d on d.request_id=w.id
      left join attendance_device_change_applications a on a.request_id=w.id where w.id=?
      """, (rs,n) -> {
   var applied=rs.getTimestamp("applied_at");
   return new ChangeReview(request,rs.getString("reason"),rs.getString("decision_reason"),applied!=null,
       rs.getObject("actor_id",Long.class),applied==null?null:applied.toInstant(),List.copyOf(actions),approvalBlocker);
  },id);
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public List<Change> list(boolean own,Long before,int limit,String username) {
  if(limit<1 || limit>100 || before!=null && before<1)throw new BusinessRuleException("Con trỏ/giới hạn không hợp lệ.");
  var actor=foundation.actor(username);if(own)foundation.self(actor,CREATE);
  var result=new ArrayList<Change>();
  for(long id:jdbc.queryForList("select request_id from attendance_device_change_receipts order by request_id desc",Long.class)) {
   var row=read(id);
   if(own && (row.requesterId()!=actor.accountId() || !Objects.equals(actor.employeeId(),row.employeeId())))continue;
   if(!foundation.canStaff(actor,row.employeeId(),resourceDate(id),own?CREATE:APPROVE,
     own?"attendance.create_device_change_protected":"attendance.approve_device_change_protected"))continue;
   // Apply pagination only after resource-date Scope and Protected Target checks.
   if((before==null || row.id()<before) && result.size()<limit)result.add(row);
  }
  return List.copyOf(result);
 }
 private java.time.LocalDate resourceDate(long id){return jdbc.queryForObject("select business_date from attendance_device_change_receipts where request_id=?",java.time.LocalDate.class,id);}
 private Change read(long id) {
  return jdbc.query("""
   select w.id,w.target_employee_id,w.requester_id,d.old_device_id,d.new_device_id,w.status,w.version,w.submitted_at,w.decided_at
   from workflow_requests w join device_change_requests d on d.request_id=w.id join attendance_device_change_receipts r on r.request_id=w.id where w.id=?
   """,(rs,n)->new Change(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getObject(4,Long.class),rs.getLong(5),rs.getString(6),rs.getLong(7),
    rs.getTimestamp(8)==null?null:rs.getTimestamp(8).toInstant(),rs.getTimestamp(9)==null?null:rs.getTimestamp(9).toInstant()),id).stream().findFirst()
    .orElseThrow(()->new ResourceNotFoundException("Không tìm thấy yêu cầu đổi thiết bị M04."));
 }
 private Long active(long employee){return jdbc.queryForList("select id from registered_devices where employee_id=? and status='ACTIVE'",Long.class,employee).stream().findFirst().orElse(null);}
 private void requirePending(long employee,long device){var d=store.device(employee,device);if(!d.status().equals("PENDING") || !d.proofReady())throw new ConflictException("Thiết bị mới chưa PENDING hoặc thiếu proof.");}
 private void requireSources(Change request){requirePending(request.employeeId(),request.newDeviceId());if(!Objects.equals(active(request.employeeId()),request.oldDeviceId()))throw new ConflictException("Thiết bị hiện hành đã đổi; cần tạo lại yêu cầu.");}
 private ConflictException stale(){return new ConflictException("Yêu cầu không còn ở trạng thái cho phép.");}
}
