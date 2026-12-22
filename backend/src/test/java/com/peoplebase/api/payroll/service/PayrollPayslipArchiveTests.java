package com.peoplebase.api.payroll.service;

import static org.assertj.core.api.Assertions.*;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("legacy")
class PayrollPayslipArchiveTests {
    @TempDir Path root;
    @Test void readsExactBytesAndRejectsSameSizeTamperingAndUnsafeKeys() throws Exception {
        var archive=new PayrollPayslipArchive(root.toString());
        byte[] data="approved payslip".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String key=UUID.randomUUID()+".html";
        var asset=new PayrollPayslipArchive.Stored(key,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)),data.length);
        Files.write(root.resolve(key),data);
        assertThat(archive.read(asset)).isEqualTo(data);
        data[0]^=1; Files.write(root.resolve(key),data);
        assertThatThrownBy(()->archive.read(asset)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->archive.read(new PayrollPayslipArchive.Stored("../secret",asset.sha256(),data.length))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->new PayrollPayslipArchive("").read(asset)).isInstanceOf(ConflictException.class);
    }
    @Test void rendererEscapesStoredLabelsAndDoesNotEmbedPrivateSourcePayload() {
        var day=LocalDate.of(2031,1,1);
        var v=new Version(1,2,"<script>alert(1)</script>",3,4,1,1,"APPROVED",true,true,day,day.plusMonths(1).minusDays(1),day.plusMonths(1),
                BigDecimal.TEN,BigDecimal.ZERO,BigDecimal.TEN);
        var detail=new Detail(v,"VND",240,240,List.of(),List.of(),List.of(new Line(5,"BASE_SALARY","EARNING",BigDecimal.TEN,6,
                "COMPENSATION",BigDecimal.ONE,BigDecimal.TEN,null,"<img src=x onerror=alert(1)>")),
                new Deductions(BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO),null);
        String html=new String(new PayrollPayslipRenderer().render(detail,1),java.nio.charset.StandardCharsets.UTF_8);
        assertThat(html).contains("&lt;script&gt;","&lt;img").doesNotContain("<script>","<img ","storage_key","rawEvidence");
    }
}
