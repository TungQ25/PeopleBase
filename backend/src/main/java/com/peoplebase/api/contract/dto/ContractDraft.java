package com.peoplebase.api.contract.dto;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractType;
import jakarta.validation.constraints.*;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ContractDraft {
    private ContractDraft() {}

    public record Candidates(@NotNull LocalDate startDate, LocalDate endDate, @Size(max = 120) String search,
                             @Min(0) Integer page, @Min(1) @Max(50) Integer size) {}
    public record Person(Long id, String code, String name) {}
    public record People(List<Person> items, long total, int page, int size) {}
    public record Saved(long id, long version) {}

    public record Decision(long version, String reason) {
        public static Decision parse(JsonNode body) {
            return parse(body, Set.of("version", "reason", "confirmed"));
        }

        private static Decision parse(JsonNode body, Set<String> fields) {
            if (!body.isObject() || !body.propertyNames().equals(fields)
                    || !body.path("confirmed").isBoolean() || !body.path("confirmed").asBoolean()) {
                throw new BusinessRuleException("Cần phiên bản, lý do và xác nhận thao tác.");
            }
            var value = body.path("version");
            if (!value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() < 0) {
                throw invalid("version", "Thiếu phiên bản hợp đồng hợp lệ.");
            }
            var raw = body.path("reason");
            String reason = raw.isString() ? raw.asString().strip() : "";
            if (reason.isBlank() || reason.indexOf(0) >= 0 || reason.length() > 2000) {
                throw invalid("reason", "Nhập lý do từ 1 đến 2.000 ký tự.");
            }
            return new Decision(value.asLong(), reason);
        }
    }

    public record Terminate(Decision decision, LocalDate terminationDate) {
        public static Terminate parse(JsonNode body) {
            var decision = Decision.parse(body, Set.of("version", "reason", "confirmed", "terminationDate"));
            var date = body.get("terminationDate");
            if (date.isString()) {
                try {
                    return new Terminate(decision, LocalDate.parse(date.asString()));
                } catch (DateTimeParseException ignored) {
                    // Use the same field error for missing and malformed dates.
                }
            }
            throw invalid("terminationDate", "Nhập ngày chấm dứt hợp lệ.");
        }
    }

    // A PATCH distinguishes omission (retain the value) from null (clear an optional date).
    public record Input(Long employeeId, Long version, JsonNode body) {
        private static final Set<String> TERMS = Set.of("code", "type", "startDate", "endDate", "signedDate");

        public static Input parse(JsonNode body, boolean create) {
            return parse(body, create ? "employeeId" : "version");
        }

        public static Input renewal(JsonNode body) {
            return parse(body, "sourceVersion");
        }

        private static Input parse(JsonNode body, String key) {
            boolean create = key.equals("employeeId");
            if (!body.isObject() || body.propertyNames().stream().anyMatch(k -> !TERMS.contains(k) && !key.equals(k))) {
                throw new BusinessRuleException("Chỉ được gửi các trường của bản nháp.");
            }
            var value = body.path(key);
            if (!value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() < (create ? 1 : 0)) {
                throw invalid(key, create ? "Chọn nhân viên hợp lệ." : "Thiếu phiên bản hợp đồng hợp lệ.");
            }
            return create ? new Input(value.asLong(), null, body) : new Input(null, value.asLong(), body);
        }

        public Terms terms(Contract existing) {
            String code = text("code", existing.getContractCode());
            if (code != null) code = code.strip();
            if (code == null || code.isEmpty() || code.indexOf(0) >= 0 || code.codePointCount(0, code.length()) > 50) {
                throw invalid("code", "Nhập số hợp đồng từ 1 đến 50 ký tự.");
            }
            ContractType type = existing.getContractType();
            if (body.has("type")) {
                String raw = text("type", null);
                try {
                    type = raw == null ? null : ContractType.valueOf(raw);
                } catch (IllegalArgumentException ignored) {
                    throw invalid("type", "Loại hợp đồng không hợp lệ.");
                }
            }
            if (type == null) throw invalid("type", "Chọn loại hợp đồng.");
            LocalDate start = date("startDate", existing.getStartDate());
            LocalDate end = date("endDate", existing.getEndDate());
            if (start == null) throw invalid("startDate", "Nhập ngày bắt đầu.");
            if (type == ContractType.INDEFINITE_TERM && end != null) {
                throw invalid("endDate", "Hợp đồng không xác định thời hạn không có ngày kết thúc.");
            }
            if (type != ContractType.INDEFINITE_TERM && (end == null || end.isBefore(start))) {
                throw invalid("endDate", "Nhập ngày kết thúc từ ngày bắt đầu trở đi.");
            }
            return new Terms(code, type, start, end, date("signedDate", existing.getSignedDate()));
        }

        private String text(String key, String fallback) {
            if (!body.has(key)) return fallback;
            var v = body.get(key);
            if (v.isNull()) return null;
            if (!v.isString()) throw invalid(key, "Giá trị không đúng định dạng.");
            return v.asString();
        }

        private LocalDate date(String key, LocalDate fallback) {
            if (!body.has(key)) return fallback;
            String raw = text(key, null);
            if (raw == null) return null;
            try {
                return LocalDate.parse(raw);
            } catch (DateTimeParseException e) {
                throw invalid(key, "Ngày không hợp lệ.");
            }
        }
    }

    private static BusinessRuleException invalid(String key, String message) {
        return new BusinessRuleException(message, Map.of(key, message));
    }

    public record Terms(String code, ContractType type, LocalDate startDate, LocalDate endDate, LocalDate signedDate) {}
}
