package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import java.math.*;
import java.time.*;
import java.util.*;

/** S09 settlement arithmetic and chronology. No bank transfer, source calculation or Payroll mutation. */
public final class FinanceRules {
    private FinanceRules() {}
    public static BigDecimal vnd(BigDecimal amount,boolean signed){
        if(amount==null || !signed&&amount.signum()<0 || amount.stripTrailingZeros().scale()>0)
            throw new BusinessRuleException("Cần số tiền VND nguyên đồng hợp lệ; thiếu khác với số 0.");
        if((long)amount.precision()-amount.scale()>131072L || amount.scale()>16383)
            throw new BusinessRuleException("Số tiền vượt giới hạn NUMERIC của nguồn lưu trữ.");
        return amount.setScale(0,RoundingMode.UNNECESSARY);
    }
    public static BigDecimal payment(BigDecimal net,BigDecimal amount,String partialReason){
        net=vnd(net,true);amount=vnd(amount,false);
        if(net.signum()<=0 || amount.signum()<=0 || amount.compareTo(net)>0)
            throw new ConflictException("Chỉ ghi giao dịch thật cho thực nhận dương; không vượt số tiền đã duyệt.");
        if(amount.compareTo(net)!=0 && blank(partialReason))
            throw new BusinessRuleException("Thanh toán từng phần cần lý do, giữ nguyên thực nhận đã duyệt.");
        return amount;
    }
    public static BigDecimal capacity(BigDecimal outstanding,BigDecimal unreconciledSuccess,BigDecimal openPending,BigDecimal resolvingPending){
        outstanding=vnd(outstanding,false);unreconciledSuccess=vnd(unreconciledSuccess,false);openPending=vnd(openPending,false);resolvingPending=vnd(resolvingPending,false);
        if(resolvingPending.compareTo(openPending)>0)throw new ConflictException("Chuỗi attempt không còn đúng nguồn đang chờ.");
        var available=outstanding.subtract(unreconciledSuccess).subtract(openPending).add(resolvingPending);
        if(available.signum()<0)throw new ConflictException("Nguồn thanh toán vượt nghĩa vụ còn lại; cần đối soát trước khi ghi thêm.");
        return available;
    }
    public static void reserve(BigDecimal amount,BigDecimal available){
        if(vnd(amount,false).compareTo(vnd(available,false))>0)throw new ConflictException("Số tiền vượt nghĩa vụ chưa được giữ chỗ hoặc có giao dịch chưa đối soát.");
    }
    public static BigDecimal reconcile(String status,BigDecimal balance,BigDecimal amount){
        balance=vnd(balance,false);amount=vnd(amount,false);if(amount.signum()==0)throw new BusinessRuleException("Không tạo đối soát giao dịch giả bằng 0.");
        var result=switch(status){case "SUCCESS"->balance.subtract(amount);case "REVERSED"->balance.add(amount);default->throw new ConflictException("Chỉ SUCCESS hoặc REVERSED có chứng cứ mới vào sổ đối soát.");};
        if(result.signum()<0)throw new ConflictException("Đối soát gây thanh toán vượt nghĩa vụ.");return result;
    }
    public static void attempt(String status,String previousStatus,boolean previousResolved,boolean reversal){
        if(!Set.of("PENDING","SUCCESS","FAILED","REVERSED").contains(status))throw new BusinessRuleException("Trạng thái thanh toán không hợp lệ.");
        if(reversal != "REVERSED".equals(status))throw new ConflictException("Reversal phải liên kết đúng SUCCESS gốc.");
        if(previousStatus!=null && (!"PENDING".equals(previousStatus)||previousResolved||!Set.of("SUCCESS","FAILED").contains(status)))
            throw new ConflictException("Chỉ được ghi kết quả một lần cho attempt đang PENDING.");
    }
    public static void chronology(LocalDate paymentDate,LocalDate approvedDate,LocalDate businessDate,LocalDate originalPaymentDate){
        if(paymentDate==null || approvedDate==null || businessDate==null || paymentDate.isBefore(approvedDate)||paymentDate.isAfter(businessDate)
                || originalPaymentDate!=null&&paymentDate.isBefore(originalPaymentDate))
            throw new ConflictException("Ngày giao dịch không đúng chronology phê duyệt hoặc giao dịch gốc.");
    }
    public static void evidenceTime(Instant occurred,Instant recorded){
        if(occurred==null||recorded==null||occurred.isAfter(recorded))throw new ConflictException("Thiếu thời điểm thực tế đã xác minh hoặc chứng cứ ở tương lai.");
    }
    public static String settlement(BigDecimal net,BigDecimal outstanding,LocalDate originalDue,LocalDate supplementary,LocalDate businessDate){
        net=vnd(net,true);outstanding=vnd(outstanding,false);
        if(net.signum()<0||outstanding.compareTo(net)>0||originalDue==null||businessDate==null)throw new ConflictException("Nguồn công nợ không hợp lệ.");
        if(net.signum()==0)return "ZERO_BALANCE_SETTLED";if(outstanding.signum()==0)return "SETTLED";
        return businessDate.isAfter(supplementary==null?originalDue:supplementary)?"OVERDUE":"OUTSTANDING";
    }
    public static BigDecimal delta(BigDecimal original,BigDecimal corrected){return vnd(corrected,true).subtract(vnd(original,true));}
    public static void adjustmentStep(String status,String action){
        boolean valid=switch(action){case "EDIT","SUBMIT"->"DRAFT".equals(status);case "APPROVE"->"PENDING_APPROVAL".equals(status);case "REJECT"->Set.of("DRAFT","PENDING_APPROVAL").contains(status);default->false;};
        if(!valid)throw new ConflictException("Sai bước điều chỉnh; nguồn đã duyệt không được sửa hoặc tự mở posting/reversal.");
    }
    public static void supplementary(LocalDate original,LocalDate supplementary,BigDecimal outstanding){
        if(original==null||supplementary==null||!supplementary.isAfter(original)||vnd(outstanding,false).signum()<=0)
            throw new BusinessRuleException("Ngoại lệ cần nghĩa vụ dương và ngày hẹn bổ sung sau hạn gốc; không đổi original_due_date.");
    }
    public static boolean blank(String value){return value==null||value.isBlank();}
}
