package com.peoplebase.api.employee.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.dto.PersonnelChange.Action;
import com.peoplebase.api.employee.dto.PersonnelChange.Assignment;
import com.peoplebase.api.employee.dto.PersonnelChange.Draft;
import com.peoplebase.api.organization.enums.ManagementLevel;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.peoplebase.api.lifecycle.enums.PersonnelChangeActionType.*;
import static com.peoplebase.api.organization.enums.ManagementLevel.*;

/** Validate the complete V5 plan before inserting either of the action groups. */
record PersonnelChangePlan(long department, long team, ManagementLevel level, List<Action> actions) {
    static PersonnelChangePlan validate(Draft input, Assignment source) {
        if (source.level() == CEO || source.teamId() == null || source.departmentId() == null)
            throw invalid("employeeId", "Phân công này không thuộc quy trình thay đổi nhân sự.");
        Action move = null, change = null;
        for (Action a : input.actions()) {
            switch (a.type()) {
                case TEAM_TRANSFER, DEPARTMENT_TRANSFER -> {
                    if (move != null || a.departmentId() == null || a.teamId() == null || a.level() != null)
                        throw invalid("actions", "Cần đúng một đích điều chuyển gồm phòng ban và nhóm.");
                    boolean same = Objects.equals(a.departmentId(), source.departmentId());
                    if ((a.type() == TEAM_TRANSFER) != same || a.teamId().equals(source.teamId()))
                        throw invalid("teamId", "Đơn vị mới không phù hợp với loại điều chuyển.");
                    move = a;
                }
                case PROMOTION, DEMOTION -> {
                    if (change != null || a.departmentId() != null || a.teamId() != null || a.level() == null)
                        throw invalid("actions", "Cần đúng một thay đổi cấp quản lý.");
                    boolean up = a.type() == PROMOTION;
                    ManagementLevel low = up ? source.level() : a.level();
                    ManagementLevel high = up ? a.level() : source.level();
                    if (!(low == EMPLOYEE && high == TEAM_MANAGER || low == TEAM_MANAGER && high == DEPARTMENT_MANAGER))
                        throw invalid("level", "Chỉ được thăng hoặc giáng một cấp giữa các cấp đã quy định.");
                    change = a;
                }
                default -> throw invalid("actions", "Đề xuất không hỗ trợ thao tác bổ nhiệm quản lý.");
            }
        }
        if (move != null && move.type() == TEAM_TRANSFER && change != null)
            throw invalid("actions", "Chỉ chuyển phòng ban mới được kết hợp thay đổi cấp quản lý.");
        return new PersonnelChangePlan(move == null ? source.departmentId() : move.departmentId(),
                move == null ? source.teamId() : move.teamId(), change == null ? source.level() : change.level(),
                move != null && change != null ? List.of(move, change) : List.copyOf(input.actions()));
    }

    static BusinessRuleException invalid(String field, String message) {
        return new BusinessRuleException(message, Map.of(field, message));
    }
}
