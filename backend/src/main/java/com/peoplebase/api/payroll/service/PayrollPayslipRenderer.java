package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.*;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;

@Component
public class PayrollPayslipRenderer {
    public byte[] render(Detail d,int revision) {
        var v=d.version();
        var html=new StringBuilder("<!doctype html><html lang=\"vi\"><meta charset=\"utf-8\"><title>Phiếu lương</title>")
                .append("<body><h1>Phiếu lương</h1><p>Kỳ: ").append(escape(v.periodCode()))
                .append(" · Nhân viên: ").append(v.employeeId()).append(" · Run: ").append(v.runVersion())
                .append(" · Bản hiển thị: ").append(revision).append(" · Mẫu: M03/1</p><p>")
                .append(v.periodStart()).append(" – ").append(v.periodEnd()).append(" · Hạn trả: ").append(v.originalDueDate())
                .append("</p><p>Công tiêu chuẩn: ").append(d.standardMinutes()).append(" phút · Công hưởng lương: ")
                .append(d.payableMinutes()).append(" phút</p><table><thead><tr><th>Khoản</th><th>Loại</th><th>VND</th><th>Công thức</th></tr></thead><tbody>");
        for(var line:d.items()) html.append("<tr><td>").append(escape(line.component())).append("</td><td>")
                .append(escape(line.direction())).append("</td><td>").append(line.amount().toPlainString())
                .append("</td><td>").append(escape(line.formula())).append("</td></tr>");
        html.append("</tbody></table><h2>Khoảng lương</h2><ul>");
        for(var segment:d.salarySegments()) html.append("<li>").append(segment.from()).append(" đến trước ").append(segment.toExclusive())
                .append(": ").append(segment.payableMinutes()).append(" / ").append(segment.standardMinutes()).append(" phút · ")
                .append(segment.amount().toPlainString()).append(" VND</li>");
        var deductions=d.confirmedDeductions();
        html.append("</ul><p>BHXH: ").append(deductions.bhxh()).append(" · BHYT: ").append(deductions.bhyt())
                .append(" · BHTN: ").append(deductions.bhtn()).append(" · PIT: ").append(deductions.pit()).append(" VND</p>")
                .append("<p>Gross: ").append(v.gross()).append(" · Khấu trừ: ").append(v.deductions()).append(" · Net: ").append(v.net()).append(" VND</p>")
                .append("<h2>Công theo ngày</h2><ul>");
        for(var credit:d.workCredits()) html.append("<li>").append(credit.date()).append(" · ").append(escape(credit.slot())).append(" · ")
                .append(credit.payableMinutes()).append(" phút · ").append(escape(credit.reason())).append("</li>");
        html.append("</ul><p>Tài liệu lưu kết quả của Run đã duyệt. Tình trạng thanh toán hiện hành được tra cứu riêng trên hệ thống.</p></body></html>");
        return html.toString().getBytes(StandardCharsets.UTF_8);
    }
    private static String escape(String text) {
        return text==null?"":text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");
    }
}
