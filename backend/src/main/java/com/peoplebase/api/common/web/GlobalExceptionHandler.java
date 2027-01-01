package com.peoplebase.api.common.web;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.exception.UnauthorizedException;
import com.peoplebase.api.auth.security.AuthenticationThrottleException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.security.access.AccessDeniedException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(org.springframework.web.multipart.MultipartException.class)
    public ResponseEntity<ApiError> handleMultipart(org.springframework.web.multipart.MultipartException exception,
                                                   HttpServletRequest request) {
        boolean tooLarge = exception instanceof org.springframework.web.multipart.MaxUploadSizeExceededException;
        return error(HttpStatus.valueOf(tooLarge ? 413 : 400),
                tooLarge ? "Tệp vượt giới hạn dung lượng cho phép." : "Dữ liệu tải tệp không hợp lệ.",
                request, Map.of());
    }

    @ExceptionHandler(AuthenticationThrottleException.class)
    public ResponseEntity<ApiError> handleThrottle(AuthenticationThrottleException exception, HttpServletRequest request) {
        HttpStatus status = exception.isUnavailable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.TOO_MANY_REQUESTS;
        var response = ResponseEntity.status(status);
        if (!exception.isUnavailable()) response.header("Retry-After", Long.toString(exception.retryAfterSeconds()));
        return response.body(new ApiError(LocalDateTime.now(), status.value(), status.name(), exception.getMessage(), request.getRequestURI(), Map.of()));
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(ResourceNotFoundException exception, HttpServletRequest request) {
        return error(HttpStatus.NOT_FOUND, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ApiError> handleUnauthorized(UnauthorizedException exception, HttpServletRequest request) {
        return error(HttpStatus.UNAUTHORIZED, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler({ConflictException.class, DataIntegrityViolationException.class})
    public ResponseEntity<ApiError> handleConflict(RuntimeException exception, HttpServletRequest request) {
        String message = exception instanceof ConflictException
                ? exception.getMessage()
                : "Dữ liệu này đang xung đột hoặc đã được sử dụng.";
        return error(HttpStatus.CONFLICT, message, request, Map.of());
    }

    @ExceptionHandler({BusinessRuleException.class, ConstraintViolationException.class})
    public ResponseEntity<ApiError> handleBadRequest(RuntimeException exception, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, exception.getMessage(), request,
                exception instanceof BusinessRuleException business ? business.getFieldErrors() : Map.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException exception, HttpServletRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fieldError : exception.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
        }
        return error(HttpStatus.BAD_REQUEST, "Dữ liệu gửi lên không hợp lệ.", request, errors);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiError> handleMalformedInput(RuntimeException exception, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "Định dạng dữ liệu gửi lên không hợp lệ.", request, Map.of());
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiError> handleMissingParameter(MissingServletRequestParameterException exception, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "Thiếu tham số bắt buộc.", request,
                Map.of(exception.getParameterName(), "Tham số này là bắt buộc."));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDenied(AccessDeniedException exception, HttpServletRequest request) {
        return error(HttpStatus.FORBIDDEN, "Bạn không có quyền thực hiện thao tác này.", request, Map.of());
    }

    private ResponseEntity<ApiError> error(
            HttpStatus status,
            String message,
            HttpServletRequest request,
            Map<String, String> fieldErrors
    ) {
        return ResponseEntity.status(status).body(new ApiError(
                LocalDateTime.now(),
                status.value(),
                status.name(),
                message,
                request.getRequestURI(),
                fieldErrors
        ));
    }
}
