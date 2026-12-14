package com.peoplebase.api.attendance.service;

import com.peoplebase.api.auth.security.TransportPeerResolver;
import com.peoplebase.api.common.exception.*;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AttendanceDeviceSecurity {
 private final boolean enabled;
 private final byte[] key;
 private final TransportPeerResolver peers;
 public AttendanceDeviceSecurity(TransportPeerResolver peers,@Value("${app.attendance.self-checkin.enabled:false}") boolean enabled,
   @Value("${app.attendance.self-checkin.audit-secret:}") String secret,@Value("${app.auth.rate-limit.secret:${APP_AUTH_RATE_LIMIT_SECRET:}}") String limiter,
   @Value("${app.security.jwt.secret:}") String jwt,@Value("${APP_EMPLOYEE_PII_KEY:}") String pii) {
  this.peers=peers; this.enabled=enabled;
  byte[] parsed=decode(secret);
  this.key=parsed.length>=32 && java.util.stream.Stream.of(limiter,jwt,pii).filter(s->!s.isBlank())
    .noneMatch(s->MessageDigest.isEqual(parsed,decode(s)))?parsed:new byte[0];
 }
 private static byte[] decode(String value){try{return Base64.getDecoder().decode(value);}catch(IllegalArgumentException ex){return new byte[0];}}
 public boolean enabled(){return enabled;}
 public boolean keyReady(){return key.length>=32;}
 public void requireReady(){if(!enabled || !keyReady()) throw new ConflictException("SELF_CHECKIN chưa được cấu hình/kích hoạt hợp lệ.");}
 public String tokenHash(String value) {
  try {
   if(value==null || !value.matches("[A-Za-z0-9_-]{43}")) throw new IllegalArgumentException();
   byte[] bytes=Base64.getUrlDecoder().decode(value);
   if(bytes.length!=32 || !Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(value)) throw new IllegalArgumentException();
   return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
  }catch(IllegalArgumentException ex){throw new BusinessRuleException("Device key phải là token ngẫu nhiên 32 byte, Base64URL không padding.");}
  catch(NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
 }
 public String peer(HttpServletRequest request) {
  try{return InetAddress.getByAddress(HexFormat.of().parseHex(peers.resolve(request))).getHostAddress();}
  catch(Exception ex){throw new BusinessRuleException("Không xác định được địa chỉ transport peer hợp lệ.");}
 }
 public String fingerprint(String peer) {
  requireReady();
  try {var mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));
   return HexFormat.of().formatHex(mac.doFinal(("M04/1/peer/"+peer).getBytes(StandardCharsets.UTF_8)));
  }catch(GeneralSecurityException ex){throw new IllegalStateException(ex);}
 }
 public String cidr(String value) {
  try {
   String[] parts=value.split("/",-1); if(parts.length!=2) throw new IllegalArgumentException();
   byte[] bytes=HexFormat.of().parseHex(peers.canonical(parts[0])); int prefix=Integer.parseInt(parts[1]);
   if(prefix<1 || prefix>bytes.length*8 || !parts[1].matches("[0-9]{1,3}")) throw new IllegalArgumentException();
   for(int bit=prefix;bit<bytes.length*8;bit++) if((bytes[bit/8] & (1<<(7-bit%8)))!=0) throw new IllegalArgumentException();
   return InetAddress.getByAddress(bytes).getHostAddress()+"/"+prefix;
  }catch(Exception ex){throw new BusinessRuleException("CIDR phải là mạng IPv4/IPv6 chuẩn, không cho phép toàn Internet hoặc hostname.");}
 }
}
