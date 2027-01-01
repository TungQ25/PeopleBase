package com.peoplebase.api.performance.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.performance.enums.KPIScoringMethod;
import java.math.*;
import java.util.*;

/** V1 arithmetic only. Callers must first authenticate and verify exact evidence/source snapshots. */
public final class KPIScoringEngine {
    private KPIScoringEngine() {}
    public record Policy(long scoringId,long ratingId,BigDecimal cap) {}
    public record Metric(long assignmentId,int revision,long scoringPolicyId,long ratingPolicyId,
            KPIScoringMethod method,BigDecimal target,BigDecimal verifiedActual,Boolean achieved,
            BigDecimal manualScore,BigDecimal overrideScore,BigDecimal weight) {}
    public record Calculated(long assignmentId,int revision,BigDecimal computedScore,BigDecimal reviewedScore,BigDecimal finalScore) {}
    public record Result(List<Calculated> metrics,BigDecimal finalScore,String rating) {}

    public static Result calculate(Policy policy,List<Metric> metrics){
        if(policy==null || policy.scoringId()<=0 || policy.ratingId()<=0 || policy.cap()==null || policy.cap().compareTo(KPIScoringReference.CAP)!=0)
            throw invalid("Cần snapshot chính sách V1 hợp lệ; không tự chọn policy hoặc trần điểm.");
        if(metrics==null || metrics.isEmpty())throw invalid("Không có bộ KPI bắt buộc đủ nguồn để tính điểm.");
        var ids=new HashSet<Long>();var weight=BigDecimal.ZERO;var sum=Fraction.of(BigDecimal.ZERO);var result=new ArrayList<Calculated>();
        for(var m:metrics){
            if(m==null || m.assignmentId()<=0 || m.revision()<=0 || !ids.add(m.assignmentId()))throw invalid("Nguồn Assignment/revision không hợp lệ hoặc bị trùng.");
            if(m.scoringPolicyId()!=policy.scoringId() || m.ratingPolicyId()!=policy.ratingId())throw invalid("Nguồn không cùng exact policy của kỳ đánh giá.");
            for(var value:Arrays.asList(m.target(),m.verifiedActual(),m.manualScore(),m.overrideScore(),m.weight()))numeric(value);
            if(m.weight()==null || m.weight().signum()<=0 || m.weight().compareTo(new BigDecimal("100"))>0)throw invalid("Trọng số KPI phải lớn hơn 0 và không quá 100%.");
            if(m.method()!=KPIScoringMethod.MANUAL && m.manualScore()!=null || m.method()!=KPIScoringMethod.BINARY && m.achieved()!=null)
                throw invalid("Không gửi kết quả của phương pháp khác vào nguồn chấm điểm.");
            if(m.method()!=KPIScoringMethod.MANUAL && (m.verifiedActual()==null || m.verifiedActual().signum()<0))throw invalid("Thiếu số thực đạt đã xác minh; không suy ra điểm 0.");
            if(m.verifiedActual()!=null && m.verifiedActual().signum()<0)throw invalid("Số thực đạt không được âm.");
            // Reuse approved V1 method validation; its decimal preview is never an aggregate input.
            var reference=KPIScoringReference.completion(m.method(),m.target(),m.verifiedActual(),m.achieved(),m.manualScore());
            var raw=switch(m.method()){
                case HIGHER_IS_BETTER -> Fraction.of(m.verifiedActual()).divide(Fraction.of(m.target())).multiply(Fraction.of(new BigDecimal("100")));
                case LOWER_IS_BETTER -> m.verifiedActual().signum()==0?Fraction.of(policy.cap()):Fraction.of(m.target()).divide(Fraction.of(m.verifiedActual())).multiply(Fraction.of(new BigDecimal("100")));
                case BINARY,MANUAL -> Fraction.of(reference);
            };
            raw=raw.min(Fraction.of(policy.cap()));
            if(m.overrideScore()!=null && (m.overrideScore().signum()<0 || m.overrideScore().compareTo(policy.cap())>0))throw invalid("Điểm override phải trong giới hạn policy.");
            var actual=m.overrideScore()==null?raw:Fraction.of(m.overrideScore());
            var reviewed=m.overrideScore()!=null?m.overrideScore():m.method()==KPIScoringMethod.MANUAL?m.manualScore():null;
            result.add(new Calculated(m.assignmentId(),m.revision(),m.method()==KPIScoringMethod.MANUAL?null:raw.display(),reviewed,actual.display()));
            weight=weight.add(m.weight());sum=sum.add(actual.multiply(Fraction.of(m.weight())).divide(Fraction.of(new BigDecimal("100"))));
        }
        if(weight.compareTo(new BigDecimal("100"))!=0)throw invalid("Tổng trọng số ACTIVE phải đủ đúng 100%; không tự chuẩn hóa hoặc áp EXEMPT.");
        var finalScore=sum.rounded();return new Result(List.copyOf(result),finalScore,KPIScoringReference.rating(finalScore));
    }
    private static BusinessRuleException invalid(String message){return new BusinessRuleException(message);}
    private static void numeric(BigDecimal value){
        // PostgreSQL unconstrained NUMERIC limits; prevent huge exponent allocation before persistence.
        if(value!=null && ((long)value.precision()-value.scale()>131072L || value.scale()>16383))throw invalid("Giá trị vượt giới hạn NUMERIC của nguồn dữ liệu.");
    }
    /** Exact rational aggregate; finite NUMERIC/display projections are never added back into it. */
    private record Fraction(BigInteger n,BigInteger d){
        Fraction {if(d.signum()<=0)throw invalid("Mẫu số không hợp lệ.");var gcd=n.gcd(d);n=n.divide(gcd);d=d.divide(gcd);}
        static Fraction of(BigDecimal value){
            numeric(value);int scale=value.scale();return scale>=0?new Fraction(value.unscaledValue(),BigInteger.TEN.pow(scale)):new Fraction(value.unscaledValue().multiply(BigInteger.TEN.pow(-scale)),BigInteger.ONE);
        }
        Fraction add(Fraction b){return new Fraction(n.multiply(b.d).add(b.n.multiply(d)),d.multiply(b.d));}
        Fraction multiply(Fraction b){return new Fraction(n.multiply(b.n),d.multiply(b.d));}
        Fraction divide(Fraction b){return new Fraction(n.multiply(b.d),d.multiply(b.n));}
        Fraction min(Fraction b){return n.multiply(b.d).compareTo(b.n.multiply(d))<=0?this:b;}
        BigDecimal display(){return new BigDecimal(n).divide(new BigDecimal(d),MathContext.DECIMAL128);}
        BigDecimal rounded(){return new BigDecimal(n).divide(new BigDecimal(d),2,RoundingMode.HALF_UP);}
    }
}
