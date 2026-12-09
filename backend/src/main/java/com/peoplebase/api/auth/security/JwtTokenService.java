package com.peoplebase.api.auth.security;

import com.peoplebase.api.auth.entity.UserAccount;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

@Service
public class JwtTokenService {

    private final JwtProperties properties;
    private final SecretKey signingKey;

    public JwtTokenService(JwtProperties properties) {
        this.properties = properties;
        this.signingKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(properties.secret()));
    }

    public IssuedToken issue(UserAccount account) {
        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plus(properties.expiration()).truncatedTo(ChronoUnit.SECONDS);
        String token = Jwts.builder()
                .issuer("peoplebase")
                .subject(account.getId().toString())
                .claim("tokenVersion", account.getTokenVersion())
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey)
                .compact();
        return new IssuedToken(token, expiresAt);
    }

    public TokenIdentity extractIdentity(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .requireIssuer("peoplebase")
                .build()
                .parseSignedClaims(token)
                .getPayload();
        Number version = claims.get("tokenVersion", Number.class);
        Date expiration = claims.getExpiration();
        if (version == null || expiration == null) throw new IllegalArgumentException("Token version and expiration are required");
        return new TokenIdentity(Long.parseLong(claims.getSubject()), version.longValue(), expiration.toInstant());
    }

    public record TokenIdentity(Long accountId, long tokenVersion, Instant expiresAt) {}

    public record IssuedToken(String value, Instant expiresAt) {
    }
}
