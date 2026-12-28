package com.peoplebase.api.performance.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.performance.enums.KPIScoringMethod;
import java.math.BigDecimal;
import java.time.*;

/** Settled S08/Owner rules only. No exemption, normalization, verification or scoring. */
public final class KPIAssignmentRules {
    public static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
    private KPIAssignmentRules() {}
    public static void terms(KPIScoringMethod method,BigDecimal target,BigDecimal weight) {
        if(weight==null || weight.signum()<=0 || weight.compareTo(new BigDecimal("100"))>0)
            throw new BusinessRuleException("Trọng số phải lớn hơn 0 và không quá 100%.");
        if(target!=null && target.signum()<0)throw new BusinessRuleException("Mục tiêu không được âm.");
        if((method==KPIScoringMethod.HIGHER_IS_BETTER || method==KPIScoringMethod.LOWER_IS_BETTER)
                && (target==null || target.signum()<=0))throw new BusinessRuleException("Mục tiêu tỷ lệ phải lớn hơn 0.");
    }
    public static BigDecimal aggregate(BigDecimal otherActive,BigDecimal proposed) {
        var total=otherActive.add(proposed);
        if(total.compareTo(new BigDecimal("100"))>0)throw new ConflictException("Tổng trọng số đang giao không được vượt 100%. Không tự cân lại trọng số.");
        return total;
    }
    public static void observed(Instant observed,Instant recorded,LocalDate start,LocalDate end,
                                LocalDate effective,LocalDate joined,LocalDate lwd,Instant cutoff) {
        var date=observed.atZone(ZONE).toLocalDate();
        if(observed.isAfter(recorded) || date.isBefore(start) || date.isAfter(end) || date.isBefore(effective)
                || joined==null || date.isBefore(joined) || lwd!=null && date.isAfter(lwd))
            throw new BusinessRuleException("Ngày ghi nhận phải thuộc kỳ và thời gian làm việc hợp lệ, không ở tương lai.");
        if(cutoff==null || recorded.isAfter(cutoff))throw new ConflictException("Đã quá hạn cập nhật tiến độ; chưa mở luồng ngoại lệ.");
    }
}
