package com.peoplebase.api.attendance.service;

import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.*;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

@Component
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class AttendanceDeviceFoundation {
 private final UserAccountRepository accounts;
 private final AuthorizationService auth;
 private final WorkflowGrantResolver grants;
 private final ScheduleAssignmentEmployeeLock employees;
 private final EmployeeIdentityService calendar;
 private final Clock clock;
 private final EntityManager em;
 public record Time(Instant at,LocalDate date,long settingsId,String timezone) {}
 public Access lock(String username) {
  accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
  var actor=auth.access(username); accounts.lockById(actor.accountId()).orElseThrow(AuthorizationService::denied);
  return auth.access(username);
 }
 public void lockEmployee(long employee){employees.lock(employee);}
 public Access actor(String username){return auth.access(username);}
 public Time time() {
  var t=calendar.lockBusinessDate(clock); var settings=calendar.lockSettingsAt(t.date(),clock);
  return new Time(t.checkedAt().truncatedTo(ChronoUnit.MICROS),t.date(),settings.settingsId(),settings.timezone());
 }
 public Proof self(Access actor,String permission) {
  if(actor.employeeId()==null || !auth.canSelf(actor,permission,actor.employeeId())) throw AuthorizationService.denied();
  var own=new Access(actor.accountId(),actor.employeeId(),actor.owner(),actor.date(),actor.level(),actor.teamId(),actor.departmentId(),actor.teamDepartmentId(),actor.roles(),
    actor.grants().stream().filter(g->g.scope()==com.peoplebase.api.auth.enums.DataScopeType.SELF).toList());
  return grants.proof(own,permission,List.of(auth.employeeAccess(actor,actor.employeeId(),actor.date())));
 }
 public Proof staff(Access actor,long employee,LocalDate date,String permission,String protectedPermission) {
  var checks=List.of(auth.employeeAccess(actor,employee,date),auth.employeeAccess(actor,employee,actor.date()));
  var proof=grants.proof(actor,permission,checks);
  var sensitive=checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
  if(!sensitive.isEmpty()) grants.proof(actor,protectedPermission,sensitive);
  return proof;
 }
 public boolean canStaff(Access actor,long employee,LocalDate date,String permission,String protectedPermission) {
  // Filter within this component so a denied row does not mark the outer read transaction rollback-only.
  try{staff(actor,employee,date,permission,protectedPermission);return true;}
  catch(org.springframework.security.access.AccessDeniedException denied){return false;}
 }
 public Proof organization(Access actor,String permission){return grants.organizationRole(actor,permission);}
 public Long protectedPermission(Access actor,long employee,LocalDate date,String permission) {
  var checks=List.of(auth.employeeAccess(actor,employee,date),auth.employeeAccess(actor,employee,actor.date())).stream()
    .filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
  if(checks.isEmpty())return null;grants.proof(actor,permission,checks);
  return ((Number)em.createNativeQuery("select id from permissions where code=:code and active",Long.class).setParameter("code",permission).getSingleResult()).longValue();
 }
 public void audit(Access actor,String action,String entity,long id,String reason,Map<String,String> data) {
  var audit=new AuditLog(); audit.setActor(accounts.getReferenceById(actor.accountId())); audit.setActorUsername(accounts.getReferenceById(actor.accountId()).getUsername());
  audit.setAction(action); audit.setEntityType(entity); audit.setEntityId(id); audit.setReason(reason);
  audit.setOccurredAt(LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC)); audit.setAfterData(new AuditData(1,data)); em.persist(audit);
 }
}
