package com.peoplebase.api.performance.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.performance.enums.KPIScoringMethod;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** A reference preview for configuration. This never verifies evidence or writes an assessment. */
public final class KPIScoringReference {
    public static final BigDecimal CAP = new BigDecimal("150");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private KPIScoringReference() {}

    public static BigDecimal completion(KPIScoringMethod method, BigDecimal target, BigDecimal actual,
                                         Boolean achieved, BigDecimal manualScore) {
        if (method == null) throw new BusinessRuleException("Chọn phương pháp chấm điểm.");
        return switch(method) {
            case HIGHER_IS_BETTER, LOWER_IS_BETTER -> {
                if (target == null || target.signum() <= 0 || actual == null || actual.signum() < 0)
                    throw new BusinessRuleException("Mục tiêu phải lớn hơn 0 và số thực đạt không âm.");
                if (method == KPIScoringMethod.LOWER_IS_BETTER && actual.signum() == 0) yield CAP;
                yield (method == KPIScoringMethod.HIGHER_IS_BETTER ? actual.divide(target,MathContext.DECIMAL128)
                        : target.divide(actual,MathContext.DECIMAL128)).multiply(HUNDRED).min(CAP);
            }
            case BINARY -> {
                if (achieved == null) throw new BusinessRuleException("Cần kết quả đã xác định; thiếu minh chứng không phải không đạt.");
                yield achieved ? HUNDRED : BigDecimal.ZERO;
            }
            case MANUAL -> {
                if (manualScore == null || manualScore.signum() < 0 || manualScore.compareTo(CAP)>0)
                    throw new BusinessRuleException("Điểm thủ công phải trong khoảng 0 đến 150.");
                yield manualScore;
            }
        };
    }

    public static BigDecimal rounded(BigDecimal finalScore) { return finalScore.setScale(2,RoundingMode.HALF_UP); }
    public static String rating(BigDecimal finalScore) {
        if (finalScore==null || finalScore.signum()<0 || finalScore.compareTo(CAP)>0)
            throw new BusinessRuleException("Điểm phải trong khoảng 0 đến 150.");
        var score=rounded(finalScore);
        for (int i=0;i<5;i++) if(score.compareTo(BigDecimal.valueOf(new int[]{80,90,100,110,120}[i]))<0)
            return new String[]{"E","D","C","B","A"}[i];
        return "S";
    }
}
