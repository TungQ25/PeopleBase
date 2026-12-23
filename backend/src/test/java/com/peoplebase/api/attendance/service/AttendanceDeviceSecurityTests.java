package com.peoplebase.api.attendance.service;

import static org.assertj.core.api.Assertions.*;
import com.peoplebase.api.auth.security.TransportPeerResolver;
import com.peoplebase.api.common.exception.*;
import java.util.Base64;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

@Tag("unit")
class AttendanceDeviceSecurityTests {
 private AttendanceDeviceSecurity security(boolean enabled,String secret){return new AttendanceDeviceSecurity(new TransportPeerResolver(),enabled,secret,"","","");}
 @Test void proofIsCanonicalAndNeverUsesForwardedAddress() {
  var s=security(true,Base64.getEncoder().encodeToString(new byte[32]));
  String token=Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]);
  assertThat(s.tokenHash(token)).hasSize(64).doesNotContain(token);
  assertThatThrownBy(()->s.tokenHash(token+"=")).isInstanceOf(BusinessRuleException.class);
  var r=new MockHttpServletRequest(); r.setRemoteAddr("192.0.2.5");r.addHeader("X-Forwarded-For","10.1.1.1");
  assertThat(s.peer(r)).isEqualTo("192.0.2.5"); assertThat(s.fingerprint(s.peer(r))).hasSize(64).doesNotContain("192.0.2.5");
 }
 @Test void missingOrSharedSecretsAndDisabledConfigurationCannotActivateCheckin() {
  assertThatThrownBy(()->security(false,"").requireReady()).isInstanceOf(ConflictException.class);
  assertThatThrownBy(()->security(true,"").requireReady()).isInstanceOf(ConflictException.class);
  String same=Base64.getEncoder().encodeToString(new byte[32]);
  assertThat(new AttendanceDeviceSecurity(new TransportPeerResolver(),true,same,same,"","").keyReady()).isFalse();
 }
 @Test void checkinRequiresBothEnablementAndAnIndependentAuditKeyOfAtLeast32Bytes() {
  String minimum = Base64.getEncoder().encodeToString(new byte[32]);
  String tooShort = Base64.getEncoder().encodeToString(new byte[31]);
  assertThatThrownBy(() -> security(true, tooShort).requireReady()).isInstanceOf(ConflictException.class);
  assertThatThrownBy(() -> security(false, minimum).requireReady()).isInstanceOf(ConflictException.class);
  assertThatCode(() -> security(true, minimum).requireReady()).doesNotThrowAnyException();
 }
 @Test void onlyCanonicalBoundedNetworksAreAccepted() {
  var s=security(false,"");assertThat(s.cidr("192.0.2.0/24")).isEqualTo("192.0.2.0/24");
  assertThat(s.cidr("2001:db8::/32")).endsWith("/32");
  for(String bad:new String[]{"0.0.0.0/0","192.0.2.1/24","example.test/24","::/0"})
   assertThatThrownBy(()->s.cidr(bad)).isInstanceOf(BusinessRuleException.class);
 }
}
