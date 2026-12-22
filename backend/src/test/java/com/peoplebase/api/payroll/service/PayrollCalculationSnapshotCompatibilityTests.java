package com.peoplebase.api.payroll.service;

import static org.assertj.core.api.Assertions.*;
import static com.peoplebase.api.payroll.service.PayrollCompensationCalculatorTests.*;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.PayrollCalculationStore;
import java.security.MessageDigest;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

@Tag("legacy")
class PayrollCalculationSnapshotCompatibilityTests {
    @Test
    void readsOriginalFormatOneWithoutInventingMealPolicyAndRejectsTamperedBytes() throws Exception {
        var current=snapshot(List.of(day(START,"OFFICIAL",rate(1,"BASE_SALARY",1000,START,null))),List.of());
        var old=new PayrollCalculationSnapshot(1,current.periodCode(),current.start(),current.end(),current.policy(),current.employees(),
                List.of(new PayrollWorkCreditSnapshotService.Employee(7,5760,240,List.of())),List.of(),List.of(),List.of(),null);
        var text=JsonMapper.builder().build().writeValueAsString(old).replace(",\"mealSchedules\":null","");
        assertThat(text).doesNotContain("mealSchedules");
        byte[] bytes=text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(bytes);
        var decoded=PayrollCalculationStore.decode(bytes,hash);
        assertThat(decoded.format()).isOne();
        assertThat(decoded.mealSchedules()).isNull();
        assertThat(decoded.work().getFirst().standardMinutes()).isEqualTo(5760);
        bytes[0]=' ';
        assertThatThrownBy(()->PayrollCalculationStore.decode(bytes,hash)).isInstanceOf(ConflictException.class);
    }
}
