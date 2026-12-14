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
public class AttendanceDeviceManagementService {
 private final AttendanceDeviceFoundation foundation;
 private final AttendanceDeviceSecurity security;
 private final AttendanceDeviceStore store;
 private final JdbcTemplate jdbc;
 public Device register(@NotNull @Valid Register input,String username) {
  var actor=foundation.lock(username); var proof=foundation.self(actor,"attendance.register_device");
  foundation.lockEmployee(actor.employeeId()); String hash=security.tokenHash(input.deviceKey());
  var time=foundation.time();
  foundation.staff(actor,actor.employeeId(),time.date(),"attendance.register_device","attendance.register_device_protected");
  var payload=Map.of("label",input.label().strip(),"hash",hash);
  var old=store.replay(input.requestKey(),actor.accountId(),"REGISTER",payload,Device.class);
  if(old.isPresent()) {
   var registeredDate=jdbc.queryForObject("select business_date from attendance_device_events where device_id=? and action='REGISTER'",java.time.LocalDate.class,old.get().id());
   foundation.staff(actor,actor.employeeId(),registeredDate,"attendance.register_device","attendance.register_device_protected");return old.get();
  }
  long device=jdbc.queryForObject("insert into registered_devices(employee_id,device_key_hash,label,created_by_id) values (?,?,?,?) returning id",Long.class,
    actor.employeeId(),"m04:v1:"+hash,input.label().strip(),actor.accountId());
  jdbc.update("insert into attendance_device_credentials(device_id,employee_id,token_hash,protocol) values (?,?,?,'M04/1')",device,actor.employeeId(),hash);
  store.event(device,"REGISTER",actor.accountId(),time,"Employee device registration");
  foundation.audit(actor,"ATTENDANCE_DEVICE_REGISTER","RegisteredDevice",device,"Employee device registration",Map.of("employeeId",actor.employeeId().toString(),"grant",proof.toString()));
  var result=store.device(actor.employeeId(),device);store.record(input.requestKey(),actor.accountId(),"REGISTER",payload,result);return result;
 }
 public Device manage(@Positive long employee,@Positive long device,@NotNull @Valid Manage input,String username) {
  var actor=foundation.lock(username);foundation.lockEmployee(employee);var time=foundation.time();
  if(Objects.equals(actor.employeeId(),employee)) throw AuthorizationService.denied();
  var proof=foundation.staff(actor,employee,time.date(),"attendance.manage_device","attendance.manage_device_protected");
  var payload=Map.of("employee",employee,"device",device,"action",input.action(),"reason",input.reason().strip());
  var old=store.replay(input.requestKey(),actor.accountId(),"MANAGE_DEVICE",payload,Device.class);if(old.isPresent()) return old.get();
  var current=store.device(employee,device);
  if(input.action()==DeviceAction.ACTIVATE) {
   if(!current.proofReady() || !current.status().equals("PENDING") || jdbc.queryForObject("select exists(select from registered_devices where employee_id=? and status='ACTIVE')",Boolean.class,employee))
    throw new ConflictException("Thiết bị chưa đủ điều kiện hoặc đã có thiết bị ACTIVE; cần workflow đổi thiết bị.");
   jdbc.update("update registered_devices set status='ACTIVE',activated_at=? where id=?",Timestamp.from(time.at()),device);
  }else{
   if(current.status().equals("REVOKED")) throw new ConflictException("Thiết bị đã thu hồi.");
   jdbc.update("update registered_devices set status='REVOKED',revoked_at=? where id=?",Timestamp.from(time.at()),device);
  }
  store.event(device,input.action().name(),actor.accountId(),time,input.reason().strip());
  foundation.audit(actor,"ATTENDANCE_DEVICE_"+input.action(),"RegisteredDevice",device,input.reason().strip(),Map.of("employeeId",Long.toString(employee),"grant",proof.toString()));
  var result=store.device(employee,device);store.record(input.requestKey(),actor.accountId(),"MANAGE_DEVICE",payload,result);return result;
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public List<Device> devices(Long employee,Long before,int limit,String username) {
  return devicesFiltered(employee,before,limit,null,username);
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public List<Device> ownDevices(Long before,int limit,String status,String username) {
  return devicesFiltered(null,before,limit,status,username);
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public Device ownDevice(long id,String username) {
  if(id<1) throw new BusinessRuleException("ID thiết bị phải lớn hơn 0.");
  return devicesFiltered(null,id==Long.MAX_VALUE?null:id+1,1,null,username).stream().filter(d->d.id()==id)
    .findFirst().orElseThrow(()->new ResourceNotFoundException("Không tìm thấy thiết bị của bạn."));
 }
 private List<Device> devicesFiltered(Long employee,Long before,int limit,String status,String username) {
  if(status!=null && !Set.of("PENDING","ACTIVE","REVOKED").contains(status)) throw new BusinessRuleException("Trạng thái thiết bị không hợp lệ.");
  if(limit<1 || limit>100 || before!=null && before<1) throw new BusinessRuleException("Con trỏ/giới hạn không hợp lệ.");
  var actor=foundation.actor(username); long target=employee==null?Objects.requireNonNullElse(actor.employeeId(),0L):employee;
  if(target<1) throw AuthorizationService.denied();
  if(Objects.equals(actor.employeeId(),target)) foundation.self(actor,"attendance.view_device");
  foundation.staff(actor,target,actor.date(),"attendance.view_device","attendance.view_device_protected");
  for(var date:jdbc.queryForList("select distinct business_date from attendance_device_events e join registered_devices d on d.id=e.device_id where d.employee_id=?",java.time.LocalDate.class,target))
   foundation.staff(actor,target,date,"attendance.view_device","attendance.view_device_protected");
  return store.devices(target,before,limit,status);
 }
 public AllowedNetwork network(@NotNull @Valid Network input,String username) {
  var actor=foundation.lock(username);var proof=foundation.organization(actor,"attendance.manage_network");var time=foundation.time();
  String code=input.code().strip().toUpperCase(Locale.ROOT),cidr=security.cidr(input.cidr());
  if(!code.matches("[A-Z0-9][A-Z0-9_-]{0,49}") || input.effectiveFrom().getNano()%1000!=0
    || input.effectiveTo()!=null && (input.effectiveTo().getNano()%1000!=0 || !input.effectiveTo().isAfter(input.effectiveFrom()))) throw new BusinessRuleException("Mã/khoảng hiệu lực mạng không hợp lệ.");
  var payload=Map.of("code",code,"cidr",cidr,"input",input);
  var old=store.replay(input.requestKey(),actor.accountId(),"NETWORK",payload,AllowedNetwork.class);if(old.isPresent()) return old.get();
  if(input.effectiveFrom().isBefore(time.at())) throw new BusinessRuleException("Không cấu hình mạng lùi thời điểm tiếp nhận.");
  var versions=store.networks(code);int revision=versions.isEmpty()?0:versions.getFirst().revision();
  if(revision!=input.expectedRevision() || revision==Integer.MAX_VALUE) throw new ConflictException("Phiên bản mạng đã đổi.");
  if(!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from document_assets where id=? and classification='ATTENDANCE_EVIDENCE' and byte_size>0 and uploaded_by_id=? and uploaded_at<=?)",Boolean.class,input.decisionAssetId(),actor.accountId(),Timestamp.from(time.at()))))
   throw new BusinessRuleException("Thiếu chứng từ phê duyệt cấu hình mạng hợp lệ.");
  if(!versions.isEmpty() && versions.getFirst().effectiveTo()==null) jdbc.update("update allowed_company_networks set effective_to=? where id=?",Timestamp.from(input.effectiveFrom()),versions.getFirst().id());
  long id=jdbc.queryForObject("insert into allowed_company_networks(code,revision_no,network,effective_from,effective_to,created_by_id) values (?,?,?::cidr,?,?,?) returning id",Long.class,
    code,revision+1,cidr,Timestamp.from(input.effectiveFrom()),input.effectiveTo()==null?null:Timestamp.from(input.effectiveTo()),actor.accountId());
  jdbc.update("insert into attendance_network_decisions(network_id,decision_asset_id,actor_id,approved_at) values (?,?,?,?)",id,input.decisionAssetId(),actor.accountId(),Timestamp.from(time.at()));
  foundation.audit(actor,"ATTENDANCE_NETWORK_REGISTER","AllowedCompanyNetwork",id,input.reason().strip(),Map.of("code",code,"revision",Integer.toString(revision+1),"grant",proof.toString()));
  var result=store.networks(code).getFirst();store.record(input.requestKey(),actor.accountId(),"NETWORK",payload,result);return result;
 }
 public List<AllowedNetwork> networks(String username){foundation.organization(foundation.actor(username),"attendance.manage_network");return store.networks(null);}
 public AllowedNetwork closeNetwork(@Positive long id,@NotNull @Valid CloseNetwork input,String username) {
  var actor=foundation.lock(username);var proof=foundation.organization(actor,"attendance.manage_network");var time=foundation.time();
  var payload=Map.of("networkId",id,"input",input);
  var replay=store.replay(input.requestKey(),actor.accountId(),"NETWORK_CLOSE",payload,AllowedNetwork.class);if(replay.isPresent())return replay.get();
  var network=store.networks(null).stream().filter(n->n.id()==id).findFirst().orElseThrow(()->new ResourceNotFoundException("Không tìm thấy mạng."));
  if(network.revision()!=input.expectedRevision() || input.effectiveTo().getNano()%1000!=0 || input.effectiveTo().isBefore(time.at())
    || !input.effectiveTo().isAfter(network.effectiveFrom()) || network.effectiveTo()!=null && !input.effectiveTo().isBefore(network.effectiveTo()))
    throw new ConflictException("Không thể đóng khoảng mạng đã thay đổi, trong quá khứ hoặc mở rộng lịch sử.");
  jdbc.update("update allowed_company_networks set effective_to=? where id=?",Timestamp.from(input.effectiveTo()),id);
  foundation.audit(actor,"ATTENDANCE_NETWORK_CLOSE","AllowedCompanyNetwork",id,input.reason().strip(),Map.of("code",network.code(),"grant",proof.toString()));
  var result=store.networks(network.code()).stream().filter(n->n.id()==id).findFirst().orElseThrow();
  store.record(input.requestKey(),actor.accountId(),"NETWORK_CLOSE",payload,result);return result;
 }
 public Readiness readiness(String username){foundation.self(foundation.actor(username),"attendance.self_checkin");return new Readiness(security.enabled(),security.keyReady(),"DIRECT_PEER","M04/1");}
}
