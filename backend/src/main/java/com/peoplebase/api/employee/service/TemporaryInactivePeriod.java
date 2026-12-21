package com.peoplebase.api.employee.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.dto.TemporaryInactive.Draft;
import com.peoplebase.api.employee.enums.EmployeeStatus;

import java.time.LocalDate;

import static com.peoplebase.api.employee.enums.EmployeeStatus.TEMPORARILY_INACTIVE;

/** V5 stores inclusive planned dates. The employee status interval ends exclusively on return. */
final class TemporaryInactivePeriod {
    private TemporaryInactivePeriod() {}

    static void validate(Draft draft,LocalDate today) {
        if (draft.reason()==null || draft.reason().isBlank() || draft.reason().length()>2000)
            throw new BusinessRuleException("Vui lòng nhập lý do, tối đa 2.000 ký tự.");
        if (draft.startDate()==null || draft.endDate()==null || draft.endDate().isBefore(draft.startDate()))
            throw new BusinessRuleException("Ngày kết thúc không được trước ngày bắt đầu.");
        if (draft.startDate().isBefore(today))
            throw new BusinessRuleException("Không thể lập đề xuất tạm ngừng hồi tố.");
        if (draft.endDate().getYear()>9999)
            throw new BusinessRuleException("Ngày kết thúc ngoài phạm vi hỗ trợ.");
    }

    static boolean canResume(EmployeeStatus current,LocalDate joined,LocalDate lastWorkingDate,
                             LocalDate start,LocalDate plannedEnd,LocalDate today) {
        return current==TEMPORARILY_INACTIVE && joined!=null && !joined.isAfter(start)
                && today.isAfter(start) && !today.isAfter(plannedEnd.plusDays(1))
                && (lastWorkingDate==null || !today.isAfter(lastWorkingDate));
    }
}
