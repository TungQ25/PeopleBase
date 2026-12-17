package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.employee.dto.PersonnelChange.Proposal;
import com.peoplebase.api.organization.enums.ManagementLevel;

import java.time.LocalDate;
import java.util.Objects;

import static com.peoplebase.api.organization.enums.ManagementLevel.*;

final class PersonnelApplicationPolicy {
    private PersonnelApplicationPolicy() {}

    static final String APPLY = "lifecycle.apply";

    static boolean authority(Access actor, Long head) {
        return actor.hasOrganization(APPLY) && (actor.owner() ||
                head != null && head.equals(actor.employeeId()) && actor.level() == DEPARTMENT_MANAGER
                        && actor.roles().contains("HR_MANAGER"));
    }

    static boolean canEndHead(Access actor) {
        return actor.owner() && actor.hasOrganization("manager_assignment.terminate")
                && actor.hasOrganization("employee.update_protected")
                && actor.hasOrganization("account.manage_protected") && actor.hasOrganization("role.assign");
    }

    record Term(long id, Long department, Long team, ManagementLevel level, LocalDate from, LocalDate to,
                boolean hr, boolean independent) {
        boolean compatible(Proposal next) {
            return level == next.level() && (level == DEPARTMENT_MANAGER && Objects.equals(department,next.departmentId())
                    || level == TEAM_MANAGER && Objects.equals(team,next.teamId()));
        }
    }

    enum Problem {
        DATE_PASSED("Đã quá ngày áp dụng. Không thể thực hiện hồi tố."),
        SOURCE_CHANGED("Phân công nguồn không còn là phân công hiện hành."),
        SAME_DAY("Phân công nguồn bắt đầu đúng ngày áp dụng. Không thể tạo khoảng hiệu lực rỗng."),
        INVALID_PLAN("Nhân viên hoặc nội dung kế hoạch không còn hợp lệ."),
        DESTINATION_INACTIVE("Phòng ban hoặc nhóm đích không còn hợp lệ."),
        FUTURE_ASSIGNMENT("Đã có phân công trong tương lai."),
        APPOINTMENT_CONFLICT("Nhiệm kỳ quản lý xung đột với phân công mới."),
        HR_BINDING("Không thể kết thúc đồng thời nhiệm kỳ và quyền Trưởng phòng Nhân sự."),
        HR_CONFIRMATION_REQUIRED("Cần xác nhận kết thúc nhiệm kỳ và vai trò Trưởng phòng Nhân sự."),
        APPROVAL_EVIDENCE("Không xác minh được đầy đủ bằng chứng phê duyệt."),
        RESERVED("Nhân viên còn kế hoạch khác đã duyệt chưa áp dụng."),
        BLOCKED("Còn vấn đề chặn cần được xử lý."),
        OUTPUT_EXISTS("Đã có kết quả gắn với đề xuất này.");

        final String message;
        Problem(String message) { this.message=message; }

        boolean permanent() {
            return this==DATE_PASSED || this==SOURCE_CHANGED || this==SAME_DAY;
        }
    }

    static Problem boundary(LocalDate date, LocalDate effective, boolean sameSource, LocalDate from) {
        if (effective.isBefore(date)) return Problem.DATE_PASSED;
        if (!sameSource) return Problem.SOURCE_CHANGED;
        if (from.equals(effective)) return Problem.SAME_DAY;
        return null;
    }
}
