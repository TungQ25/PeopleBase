package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.*;
import com.peoplebase.api.common.exception.*;
import java.sql.Timestamp;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;

@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class AttendanceDeviceStore {
 private final JdbcTemplate jdbc;
 private static final JsonMapper JSON=JsonMapper.builder().build();
 public <T> Optional<T> replay(UUID key,long actor,String operation,Object payload,Class<T> type) {
  return jdbc.query("select actor_id=? and operation=? and payload=?::jsonb,result::text from attendance_device_commands where request_key=?",
   (rs,n)->{if(!rs.getBoolean(1)) throw new ConflictException("Mã yêu cầu đã dùng cho dữ liệu/người khác.");return JSON.readValue(rs.getString(2),type);},
   actor,operation,JSON.writeValueAsString(payload),key).stream().findFirst();
 }
 public void record(UUID key,long actor,String operation,Object payload,Object result) {
  jdbc.update("insert into attendance_device_commands(request_key,actor_id,operation,payload,result) values (?,?,?,?::jsonb,?::jsonb)",
   key,actor,operation,JSON.writeValueAsString(payload),JSON.writeValueAsString(result));
 }
 public List<Device> devices(long employee,Long before,int limit) {
  return devices(employee,before,limit,null);
 }
 public List<Device> devices(long employee,Long before,int limit,String status) {
  return jdbc.query("""
   select d.id,d.employee_id,d.label,d.status,d.created_at,d.activated_at,d.revoked_at,c.device_id is not null
   from registered_devices d left join attendance_device_credentials c on c.device_id=d.id
   where d.employee_id=? and (?::bigint is null or d.id<?) and (?::text is null or d.status=?) order by d.id desc limit ?
   """,(rs,n)->new Device(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),rs.getTimestamp(5).toInstant(),
    rs.getTimestamp(6)==null?null:rs.getTimestamp(6).toInstant(),rs.getTimestamp(7)==null?null:rs.getTimestamp(7).toInstant(),rs.getBoolean(8)),employee,before,before,status,status,limit);
 }
 public Device device(long employee,long device) {
  return devices(employee,device==Long.MAX_VALUE?null:device+1,1).stream().filter(d->d.id()==device).findFirst().orElseThrow(()->new ResourceNotFoundException("Không tìm thấy thiết bị."));
 }
 public void event(long device,String action,long actor,com.peoplebase.api.attendance.service.AttendanceDeviceFoundation.Time time,String reason) {
  jdbc.update("insert into attendance_device_events(device_id,action,actor_id,business_date,occurred_at,reason) values (?,?,?,?,?,?)",device,action,actor,time.date(),Timestamp.from(time.at()),reason);
 }
 public List<AllowedNetwork> networks(String code) {
  return jdbc.query("""
   select id,code,revision_no,network::text,effective_from,effective_to from allowed_company_networks
   where (?::text is null or code=?) order by code,revision_no desc
   """,(rs,n)->new AllowedNetwork(rs.getLong(1),rs.getString(2),rs.getInt(3),rs.getString(4),rs.getTimestamp(5).toInstant(),
    rs.getTimestamp(6)==null?null:rs.getTimestamp(6).toInstant()),code,code);
 }
}
