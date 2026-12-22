package com.peoplebase.api.config;

import com.peoplebase.api.attendance.entity.*;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.*;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.employee.entity.*;
import com.peoplebase.api.leave.entity.*;
import com.peoplebase.api.lifecycle.entity.*;
import com.peoplebase.api.organization.entity.*;
import com.peoplebase.api.overtime.entity.*;
import com.peoplebase.api.performance.entity.*;
import com.peoplebase.api.payroll.entity.*;
import com.peoplebase.api.workflow.entity.*;
import java.util.stream.Stream;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;

/** Accepted V1-V11 graph. Lifecycle case/task and recruitment remain deferred. */
@Configuration(proxyBeanMethods = false)
public class PersistenceConfiguration {
    @Bean
    PersistenceManagedTypes persistenceManagedTypes() {
        return PersistenceManagedTypes.of(Stream.of(
                Department.class, Team.class, Position.class, EmployeeAssignment.class,
                ManagerAssignment.class, OrganizationSettings.class, Employee.class, EmployeeType.class,
                EmployeeStatusPeriod.class, EmployeeHistory.class, UserAccount.class, Role.class,
                Permission.class, AccountRole.class, RolePermission.class, ManagementLevelPermission.class,
                AccountActionToken.class, AuditLog.class, WorkflowRequest.class, ApprovalTask.class,
                ApprovalDecision.class, PersonnelChangeRequest.class, PersonnelChangeAction.class, TemporaryInactiveRequest.class,
                ResignationRequest.class, Contract.class, WorkSchedule.class, WorkScheduleDay.class,
                EmployeeScheduleAssignment.class, WorkCalendarDay.class, Shift.class, ShiftRevision.class,
                ScheduledShift.class, AttendancePolicyVersion.class, RegisteredDevice.class, MissingAttendanceRequest.class,
                DeviceChangeRequest.class, AttendanceLog.class, AttendanceLogRevision.class, AttendanceResult.class,
                AttendanceIssue.class, AttendanceCycle.class, AttendanceCycleSchedule.class, AttendancePeriod.class, AttendancePeriodVersion.class,
                LeaveType.class, LeavePolicy.class, LeavePolicyAssignment.class, LeaveEntitlement.class,
                LeaveRequest.class, LeaveRequestDay.class, LeaveCancellationRequest.class, LeaveBalanceTransaction.class,
                OvertimePolicy.class, CompensatoryPolicy.class, OvertimeWindow.class, OvertimeRequest.class,
                OvertimeRequestDetail.class, CompensatoryLeaveAccount.class, PerformanceCycle.class, KPIDefinition.class,
                EmployeeKPIAssignment.class, PerformanceReview.class, KPIAssignmentRevision.class, KPIBonusAward.class,
                PayComponent.class, PayrollPolicy.class, CompensationAssignment.class, PayrollPeriod.class,
                Payslip.class, PayrollItem.class, PayrollSourceSnapshot.class, PayrollRun.class,
                PayrollPaymentInstruction.class, PayrollAdjustment.class
        ).map(Class::getName).toArray(String[]::new));
    }
}
