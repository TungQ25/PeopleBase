package com.peoplebase.api.performance.service;

import com.peoplebase.api.common.exception.ConflictException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Workflow gates shared by API capabilities and writers. No permission or exception is inferred here. */
public final class KPIReviewRules {
    private KPIReviewRules() {}
    public static void evaluating(String status,Instant cutoff,Instant deadline,Instant now){
        if(!"EVALUATING".equals(status) || cutoff==null || deadline==null || now.isBefore(cutoff) || now.isAfter(deadline))
            throw new ConflictException("Cần kỳ EVALUATING, đã đóng tiến độ và còn hạn đánh giá; chưa mở ngoại lệ.");
    }
    public static void fullWeight(List<BigDecimal> weights){
        if(weights.isEmpty() || weights.stream().anyMatch(w->w==null || w.signum()<=0 || w.compareTo(new BigDecimal("100"))>0)
                || weights.stream().reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(new BigDecimal("100"))!=0)
            throw new ConflictException("Review cần đúng 100% trọng số ACTIVE, không tự chuẩn hóa.");
    }
    public static void transition(String from,String action){
        boolean allowed=switch(action){
            case "START" -> "DRAFT".equals(from);
            case "SUBMIT" -> "UNDER_MANAGER_REVIEW".equals(from);
            case "APPROVE","RETURN_FOR_REVISION" -> "PENDING_APPROVAL".equals(from);
            case "LOCK" -> "APPROVED".equals(from);
            default -> false;
        };
        if(!allowed)throw new ConflictException("Action không hợp lệ ở trạng thái Review hiện tại.");
    }
    public static void independent(Long actorEmployee,long subject,Long reviewerEmployee,boolean approval){
        if(actorEmployee==null || actorEmployee==subject || approval && Objects.equals(actorEmployee,reviewerEmployee))
            throw new ConflictException("Review cần Employee độc lập; không tự đánh giá hoặc tự duyệt.");
    }
}
