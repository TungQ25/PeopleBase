package com.peoplebase.api.performance.service;

import com.peoplebase.api.common.exception.*;
import java.math.*;
import java.time.Instant;
import java.util.*;

/** S08 V1 amount/lifecycle rules only. Source, eligibility and authorization require separate proofs. */
public final class KPIBonusRules {
    private KPIBonusRules() {}
    private static final Map<String,BigDecimal> COEFFICIENTS=Map.of(
        "E",BigDecimal.ZERO,"D",new BigDecimal("0.5"),"C",new BigDecimal("0.8"),
        "B",BigDecimal.ONE,"A",new BigDecimal("1.2"),"S",new BigDecimal("1.5"));
    private static final Map<String,String> SPANS=Map.of("E","[0,80)","D","[80,90)","C","[90,100)","B","[100,110)","A","[110,120)","S","[120,150]");
    public static void tier(String rating,String span,BigDecimal coefficient){
        if(rating==null || !SPANS.containsKey(rating) || !Objects.equals(SPANS.get(rating),span)
                || coefficient==null || coefficient.compareTo(COEFFICIENTS.get(rating))!=0)
            throw new ConflictException("Cần đủ ngưỡng và hệ số V1 chính xác, không khoảng trống hoặc bậc tùy ý.");
    }
    public static BigDecimal money(BigDecimal amount){
        if(amount==null || amount.signum()<0 || amount.stripTrailingZeros().scale()>0)
            throw new BusinessRuleException("Số tiền VND phải được nhập rõ, không âm và nguyên đồng.");
        if((long)amount.precision()-amount.scale()>131072L || amount.scale()>16383)
            throw new BusinessRuleException("Số tiền vượt giới hạn NUMERIC của nguồn lưu trữ.");
        return amount.setScale(0,RoundingMode.UNNECESSARY);
    }
    public static BigDecimal calculated(BigDecimal base,String currency,BigDecimal score,String rating,BigDecimal coefficient){
        base=money(base);
        if(!"VND".equals(currency))throw new ConflictException("Chính sách thưởng V1 chỉ dùng VND.");
        if(score==null || score.stripTrailingZeros().scale()>2 || !Objects.equals(KPIScoringReference.rating(score),rating)
                || coefficient==null || !COEFFICIENTS.containsKey(rating) || coefficient.compareTo(COEFFICIENTS.get(rating))!=0)
            throw new ConflictException("Điểm, xếp loại hoặc hệ số không khớp chính sách V1 đã khóa.");
        return money(base.multiply(coefficient).setScale(0,RoundingMode.HALF_UP));
    }
    public static BigDecimal proposed(BigDecimal calculated,BigDecimal proposed,String adjustmentReason){
        calculated=money(calculated);proposed=money(proposed);
        if(calculated.compareTo(proposed)!=0 && (adjustmentReason==null || adjustmentReason.isBlank()))
            throw new BusinessRuleException("Đề xuất khác số tính cần lý do điều chỉnh; không tự áp hạn mức tăng giảm.");
        return proposed;
    }
    public static void transition(String status,String action){
        boolean allowed=switch(action){
            case "SUBMIT","CANCEL" -> "DRAFT".equals(status);
            case "APPROVE","REQUEST_REVISION","REJECT" -> "PENDING_APPROVAL".equals(status);
            case "REVISE" -> Set.of("NEEDS_REVISION","REJECTED","CANCELLED").contains(status);
            default -> false;
        };
        if(!allowed)throw new ConflictException("Thao tác không hợp lệ ở bước đề xuất hiện tại; correction sau duyệt chưa mở.");
    }
    public static void payout(String status,Instant firstInputLockedAt,boolean historyUnknown){
        if(!"OPEN".equals(status) || firstInputLockedAt!=null || historyUnknown)
            throw new ConflictException("Kỳ chi trả không còn trước lần khóa đầu tiên hoặc thiếu lịch sử; cần chọn kỳ hợp lệ, không tự chuyển kỳ.");
    }
}
