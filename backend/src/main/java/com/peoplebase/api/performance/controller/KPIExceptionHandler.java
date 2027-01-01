package com.peoplebase.api.performance.controller;

import com.peoplebase.api.common.web.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.util.Map;

/** Render dependency failures without a servlet /error redispatch changing their status to 401. */
@RestControllerAdvice(assignableTypes={KPIReviewController.class,KPIAssignmentController.class,KPIMyPerformanceController.class,KPIFoundationController.class,KPIBonusController.class,KPIBonusPolicyController.class})
public class KPIExceptionHandler {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ApiError> dependency(ResponseStatusException failure,HttpServletRequest request){
        int code=failure.getStatusCode().value();boolean unavailable=code==503;
        return ResponseEntity.status(failure.getStatusCode()).body(new ApiError(LocalDateTime.now(),code,
            unavailable?"SERVICE_UNAVAILABLE":"KPI_REQUEST_REJECTED",
            unavailable?"Dịch vụ minh chứng KPI chưa sẵn sàng.":"Yêu cầu KPI không thể thực hiện.",request.getRequestURI(),Map.of()));
    }
}
