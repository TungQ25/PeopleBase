package com.peoplebase.api.employee.service;

import com.peoplebase.api.employee.entity.Employee;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import javax.crypto.*;
import javax.crypto.spec.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;

/** Synthetic PII and a separate random fixture key; never connects to development databases. */
@EnabledIfSystemProperty(named="base02.pii.pg",matches="jdbc:postgresql://127\\.0\\.0\\.1:55443/peoplebase_base02_pii_[a-f0-9]+")
@Tag("integration")
@Tag("postgres")
class EmployeePiiPostgresRoundTripTests {
    static final String VALUE="123456789012";
    final String url=System.getProperty("base02.pii.pg");
    @BeforeAll static void migrateFixture() {
        Flyway.configure().dataSource(System.getProperty("base02.pii.pg"),"base01_test","").locations("classpath:db/migration").load().migrate();
    }
    byte[] key(){byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);return bytes;}
    byte[] decrypt(byte[] key,byte[] stored) throws Exception {
        Mac derivation=Mac.getInstance("HmacSHA256");derivation.init(new SecretKeySpec(key,"HmacSHA256"));
        byte[] encryptionKey=derivation.doFinal("PeopleBase CCCD encryption v1".getBytes(StandardCharsets.UTF_8));
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(encryptionKey,"AES"),new GCMParameterSpec(128,Arrays.copyOfRange(stored,0,12)));
        return cipher.doFinal(Arrays.copyOfRange(stored,12,stored.length));
    }
    @Test void realPostgresPersistsAuthenticatedCiphertextAndStableFingerprint() throws Exception {
        byte[] key=key();var protection=new EmployeeIdentityProtection(Base64.getEncoder().encodeToString(key));
        var employee=new Employee();assertThat(protection.replaceIfChanged(employee,VALUE)).isTrue();
        byte[] first=employee.getCccdCiphertext().clone();String fingerprint=employee.getCccdFingerprint();
        assertThat(first).hasSize(12+VALUE.length()+16);assertThat(fingerprint).matches("[0-9a-f]{64}");
        assertThat(new String(first,StandardCharsets.ISO_8859_1)).doesNotContain(VALUE);
        assertThat(protection.replaceIfChanged(employee,VALUE)).isFalse();assertThat(employee.getCccdCiphertext()).isEqualTo(first);
        try(var c=DriverManager.getConnection(url,"base01_test","")) {
            c.setAutoCommit(false);
            try(var insert=c.prepareStatement("""
                INSERT INTO employees(employee_code,company_email,first_name,last_name,date_of_birth,gender,
                  personal_email,phone,address,cccd_ciphertext,cccd_fingerprint,employee_type_id,hire_date)
                VALUES ('BASE02_PII','pii-fixture@peoplebase.test','Synthetic','Fixture',DATE '1990-01-01','OTHER',
                  'synthetic@peoplebase.test','123','Synthetic fixture',?,?,
                  (SELECT id FROM employee_types WHERE code='REGULAR'),DATE '2026-01-01') RETURNING id
                """)) {
                insert.setBytes(1,first);insert.setString(2,fingerprint);long id;
                try(var r=insert.executeQuery()){r.next();id=r.getLong(1);}
                try(var read=c.prepareStatement("SELECT cccd_ciphertext,cccd_fingerprint FROM employees WHERE id=?")) {
                    read.setLong(1,id);try(var r=read.executeQuery()){r.next();assertThat(r.getString(2)).isEqualTo(fingerprint);assertThat(new String(decrypt(key,r.getBytes(1)),StandardCharsets.UTF_8)).isEqualTo(VALUE);}
                }
            } finally {c.rollback();}
        }
    }
    @Test void randomNonceAndAuthenticationRejectTamperingAndWrongKey() throws Exception {
        byte[] key=key();var protection=new EmployeeIdentityProtection(Base64.getEncoder().encodeToString(key));
        var one=new Employee();var two=new Employee();protection.replaceIfChanged(one,VALUE);protection.replaceIfChanged(two,VALUE);
        assertThat(one.getCccdCiphertext()).isNotEqualTo(two.getCccdCiphertext());assertThat(one.getCccdFingerprint()).isEqualTo(two.getCccdFingerprint());
        byte[] changed=one.getCccdCiphertext().clone();changed[changed.length-1]^=1;
        assertThatThrownBy(()->decrypt(key,changed)).isInstanceOf(AEADBadTagException.class);
        assertThatThrownBy(()->decrypt(key(),one.getCccdCiphertext())).isInstanceOf(AEADBadTagException.class);
    }
    @Test void missingMalformedOrWrongLengthKeysCannotModifyIdentity() {
        for(String invalid:List.of("","invalid!",Base64.getEncoder().encodeToString(new byte[31]),Base64.getEncoder().encodeToString(new byte[33]))) {
            var employee=new Employee();assertThatThrownBy(()->new EmployeeIdentityProtection(invalid).replaceIfChanged(employee,VALUE)).isInstanceOfAny(IllegalStateException.class,IllegalArgumentException.class);
            assertThat(employee.getCccdCiphertext()).isNull();assertThat(employee.getCccdFingerprint()).isNull();
        }
    }
}
