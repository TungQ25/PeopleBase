package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.web.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDateTime;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(assignableTypes={FinanceController.class,FinanceReportController.class})
class FinanceExceptionHandler {
    @ExceptionHandler({org.springframework.orm.jpa.JpaSystemException.class,org.springframework.transaction.TransactionSystemException.class})
    ResponseEntity<ApiError> transaction(RuntimeException failure,HttpServletRequest request){
        boolean conflict=false;var seen=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable,Boolean>());
        for(Throwable cause=failure;cause!=null&&seen.add(cause);cause=cause.getCause())if(cause instanceof java.sql.SQLException sql){
            String state=sql.getSQLState();conflict=state!=null&&(state.startsWith("23")||java.util.Set.of("40001","40P01","55P03").contains(state));
            if(conflict)break;
        }
        int status=conflict?409:500;
        return ResponseEntity.status(status).body(new ApiError(LocalDateTime.now(),status,conflict?"CONFLICT":"INTERNAL_SERVER_ERROR",
            conflict?"Giao dịch chưa được ghi nhận do xung đột nguồn hoặc ràng buộc; hãy tải lại dữ liệu.":"Không thể ghi nhận giao dịch Tài chính.",request.getRequestURI(),Map.of()));
    }
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ApiError> dependency(ResponseStatusException failure,HttpServletRequest request){
        int status=failure.getStatusCode().value();
        return ResponseEntity.status(status).body(new ApiError(LocalDateTime.now(),status,status==503?"SERVICE_UNAVAILABLE":"FINANCE_REQUEST_REJECTED",
            status==503?"Dịch vụ xác minh Tài chính chưa đủ điều kiện.":"Yêu cầu Tài chính không thể thực hiện.",request.getRequestURI(),Map.of()));
    }
}
