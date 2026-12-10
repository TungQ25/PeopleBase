package com.peoplebase.api.employee.service;

import com.peoplebase.api.employee.entity.Employee;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

@Component
class EmployeeIdentityProtection {

    private final SecureRandom random = new SecureRandom();
    private final String encodedKey;

    EmployeeIdentityProtection(@Value("${APP_EMPLOYEE_PII_KEY:}") String encodedKey) {
        this.encodedKey = encodedKey;
    }

    boolean replaceIfChanged(Employee employee, String number) {
        byte[] master = Base64.getDecoder().decode(encodedKey);
        if (master.length != 32) {
            throw new IllegalStateException("Employee identification requires a configured 256-bit key.");
        }
        try {
            byte[] value = number.getBytes(StandardCharsets.UTF_8);
            byte[] equalityKey = hmac(master, "PeopleBase CCCD equality v1".getBytes(StandardCharsets.UTF_8));
            String fingerprint = HexFormat.of().formatHex(hmac(equalityKey, value));
            if (fingerprint.equals(employee.getCccdFingerprint())) {
                return false;
            }
            byte[] encryptionKey = hmac(master, "PeopleBase CCCD encryption v1".getBytes(StandardCharsets.UTF_8));
            byte[] nonce = new byte[12];
            random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"), new GCMParameterSpec(128, nonce));
            byte[] ciphertext = cipher.doFinal(value);
            employee.setCccdCiphertext(ByteBuffer.allocate(nonce.length + ciphertext.length).put(nonce).put(ciphertext).array());
            employee.setCccdFingerprint(fingerprint);
            return true;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not protect the employee identification number.", e);
        }
    }

    private byte[] hmac(byte[] key, byte[] value) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(value);
    }
}
