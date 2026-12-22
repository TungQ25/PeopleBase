package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.ScheduleCorrectionDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.attendance.entity.ShiftRevision;
import com.peoplebase.api.attendance.repository.*;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class ScheduleSourceHistoryService {
    private final ScheduleCorrectionRepository corrections;
    private final SchedulePreviewSourceRepository sources;
    private final ShiftRevisionRepository revisions;
    private final ShiftRepository shifts;
    private final EmployeeRepository employees;
    private final AuthorizationService authorization;

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ,
            propagation = Propagation.REQUIRES_NEW)
    public List<CorrectionHistory> history(
            Long employee, @NotNull @Valid PreviewRequest request, String username) {
        ScheduleGenerationService.validateRange(request.from(), request.to());
        var access = authorization.access(username);
        authorization.requireOrganization(access, ScheduledShiftPreviewService.VIEW_SOURCE);
        SortedSet<LocalDate> dates =
                new TreeSet<>(sources.authorityDates(employee, request.from(), request.to()));
        dates.add(request.from());
        dates.add(request.to().minusDays(1));
        for (var date : dates)
            if (!authorization.canEmployee(
                    access,
                    ScheduledShiftPreviewService.VIEW_SOURCE,
                    ScheduledShiftPreviewService.VIEW_SOURCE_PROTECTED,
                    employee,
                    date)) throw AuthorizationService.denied();
        if (!employees.existsById(employee))
            throw new ResourceNotFoundException("Không tìm thấy Employee.");
        List<CorrectionHistory> output = new ArrayList<>();
        for (var row : corrections.history(employee, request.from(), request.to())) {
            List<Candidate> slots =
                    corrections.revisionIds(row.getId()).stream()
                            .map(
                                    id -> {
                                        ShiftRevision revision =
                                                revisions
                                                        .findById(id)
                                                        .orElseThrow(
                                                                () ->
                                                                        new ResourceNotFoundException(
                                                                                "Không tìm thấy"
                                                                                    + " Shift"
                                                                                    + " revision"
                                                                                    + " nguồn."));
                                        var shift =
                                                shifts.findById(revision.getShiftId())
                                                        .orElseThrow(
                                                                () ->
                                                                        new ResourceNotFoundException(
                                                                                "Không tìm thấy"
                                                                                    + " Shift"
                                                                                    + " nguồn."));
                                        return new Candidate(
                                                shift.getSlot(),
                                                shift.getId(),
                                                new RevisionSource(
                                                        revision.getId(),
                                                        revision.getRevisionNo(),
                                                        revision.getEffectiveFrom(),
                                                        revision.getEffectiveTo(),
                                                        revision.getStartTime(),
                                                        revision.getEndTime(),
                                                        revision.getCheckinFrom(),
                                                        revision.getCheckinTo(),
                                                        revision.getCheckoutFrom(),
                                                        revision.getCheckoutTo(),
                                                        revision.getLateGraceMinutes(),
                                                        revision.getEarlyGraceMinutes()));
                                    })
                            .toList();
            var invalidations =
                    corrections.invalidations(row.getId()).stream()
                            .map(
                                    i ->
                                            new InvalidationReference(
                                                    i.getId(),
                                                    i.getResultId(),
                                                    i.getMatchId(),
                                                    i.getReconciliationRunId(),
                                                    i.getIssueId(),
                                                    i.getIssueState(),
                                                    i.getBlocking()))
                            .toList();
            output.add(
                    new CorrectionHistory(
                            row.getId(),
                            row.getWorkDate(),
                            row.getRevisionNo(),
                            row.getRevisionNo() == 1 ? null : row.getRevisionNo() - 1,
                            row.getAnchorShiftId(),
                            row.getScheduleId(),
                            row.getSettingsId(),
                            row.getTimezone(),
                            row.getCalendarId(),
                            row.getCalendarType(),
                            row.getCalendarRevisionNo(),
                            row.getInclusionId(),
                            slots,
                            row.getReason(),
                            row.getCreatedById(),
                            row.getCreatedAt(),
                            invalidations));
        }
        return List.copyOf(output);
    }
}
