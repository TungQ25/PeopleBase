package com.peoplebase.api.auth.service;

import com.peoplebase.api.auth.entity.AccountActionToken;
import com.peoplebase.api.auth.entity.AccountActionToken.Purpose;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.util.TextNormalizer;
import com.peoplebase.api.auth.security.AuthenticationRateLimiter;
import com.peoplebase.api.auth.security.AuthenticationThrottleException;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Properties;

@Service
@RequiredArgsConstructor
public class AccountProvisioningService {

    private final AccountService accountService;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final EntityManager em;
    private final AuthAudit audit;
    private final PlatformTransactionManager transactionManager;
    private final AuthenticationRateLimiter rateLimiter;
    private final SecureRandom random = new SecureRandom();

    @Value("${app.auth.activation-ttl:PT24H}")
    private Duration activationTtl;
    @Value("${app.auth.reset-ttl:PT30M}")
    private Duration resetTtl;
    @Value("${app.auth.resend-cooldown:PT1M}")
    private Duration cooldown;
    @Value("${app.auth.mail-from:}")
    private String from;
    @Value("${app.auth.frontend-url:}")
    private String frontendUrl;
    @Value("${app.auth.test-smtp-port:0}")
    private int testSmtpPort;

    public enum Delivery { SENT, UNSENT, NOT_NEEDED }

    public Delivery initialActivation(Long accountId, String actorUsername) {
        try { return deliver(accountId, Purpose.ACTIVATION, actorUsername, false); }
        catch (AuthenticationThrottleException suppressed) { return Delivery.UNSENT; }
    }

    public Delivery resendActivation(Long accountId, String actorUsername) {
        return deliver(accountId, Purpose.ACTIVATION, actorUsername, true);
    }

    public Delivery resendActivation(Long accountId, String actorUsername, String reason) {
        if (reason != null && reason.length() > 2000) throw new BusinessRuleException("Lý do không được vượt quá 2000 ký tự.");
        return deliver(accountId, Purpose.ACTIVATION, actorUsername, true, reason == null || reason.isBlank() ? null : reason.strip());
    }

    public record ActivationOptions(boolean eligible, String destination, Instant retryAt, Instant serverTime) {}

    public ActivationOptions activationOptions(Long accountId, String username) {
        return deliveryOptions(accountId, username, Purpose.ACTIVATION, "account.resend_activation");
    }

    public ActivationOptions passwordResetOptions(Long accountId, String username) {
        return deliveryOptions(accountId, username, Purpose.PASSWORD_RESET, "account.reset_password");
    }

    public Delivery adminResetPassword(Long accountId, String username, String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 2000) {
            throw new BusinessRuleException("Lý do bắt buộc và không được vượt quá 2000 ký tự.");
        }
        return deliver(accountId, Purpose.PASSWORD_RESET, username, true, reason.strip());
    }

    private ActivationOptions deliveryOptions(Long accountId, String username, Purpose purpose, String permission) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            UserAccount account = accountService.lockAccount(accountId);
            var actor = authorization.access(username);
            accountService.authorizeMemberAction(actor, "account.view", account);
            accountService.authorizeMemberAction(actor, permission, account);
            Instant time = now();
            if (!accepts(account, purpose)) return new ActivationOptions(false, null, null, time);
            Instant retryAt = em.createQuery("""
                    from AccountActionToken t where t.account = :account and t.purpose = :purpose
                    and t.revokedAt is null and t.consumedAt is null
                    """, AccountActionToken.class).setParameter("account", account).setParameter("purpose", purpose)
                    .getResultList().stream().map(t -> t.getExpiresAt().isBefore(t.getIssuedAt().plus(cooldown))
                            ? t.getExpiresAt() : t.getIssuedAt().plus(cooldown)).filter(t -> t.isAfter(time)).findFirst().orElse(null);
            String email = account.getEmployee().getPersonalEmail();
            int at = email == null ? -1 : email.indexOf('@');
            String masked = at > 0 ? email.substring(0, 1) + "***@" + email.substring(at + 1) : null;
            return new ActivationOptions(true, masked, retryAt, time);
        });
    }

    public void requestPasswordReset(String username) {
        accounts.findByUsernameIgnoreCase(TextNormalizer.username(username))
                .ifPresent(account -> deliver(account.getId(), Purpose.PASSWORD_RESET, null, false));
    }

    public void activate(String token, String password) {
        consume(token, password, Purpose.ACTIVATION);
    }

    public void resetPassword(String token, String password) {
        consume(token, password, Purpose.PASSWORD_RESET);
    }

    private Delivery deliver(Long accountId, Purpose purpose, String username, boolean manual) {
        return deliver(accountId, purpose, username, manual, null);
    }

    private Delivery deliver(Long accountId, Purpose purpose, String username, boolean manual, String reason) {
        var transaction = new TransactionTemplate(transactionManager);
        Issued issued = transaction.execute(status -> issue(accountId, purpose, username, manual, reason));
        if (issued == null) return Delivery.NOT_NEEDED;

        boolean sent = send(issued, purpose);
        transaction.executeWithoutResult(status -> {
            UserAccount account = accountService.lockAccount(accountId);
            if (!sent) {
                AccountActionToken token = em.find(AccountActionToken.class, issued.id());
                if (token.getConsumedAt() == null && token.getRevokedAt() == null) token.setRevokedAt(now());
            }
            UserAccount actor = username == null ? null : accounts.findByUsernameIgnoreCase(username).orElse(null);
            audit.record(actor, sent ? "ACCOUNT_EMAIL_SENT" : "ACCOUNT_EMAIL_FAILED", "UserAccount", accountId,
                    Map.of(), Map.of("purpose", purpose.name(), "requestId", issued.id().toString()), reason);
        });
        return sent ? Delivery.SENT : Delivery.UNSENT;
    }

    private Issued issue(Long accountId, Purpose purpose, String username, boolean manual, String reason) {
        UserAccount account = accountService.lockAccount(accountId);
        var budgets = new LinkedHashMap<AuthenticationRateLimiter.Rule, String>();
        if (manual) {
            var actor = authorization.access(username);
            accountService.authorizeMemberAction(actor,
                    purpose == Purpose.ACTIVATION ? "account.resend_activation" : "account.reset_password", account);
            budgets.put(purpose == Purpose.ACTIVATION ? AuthenticationRateLimiter.Rule.RESEND_ACTOR
                    : AuthenticationRateLimiter.Rule.ADMIN_RESET_ACTOR, actor.accountId().toString());
        }
        boolean adminReset = manual && purpose == Purpose.PASSWORD_RESET;
        if (!accepts(account, purpose)) {
            if (adminReset) throw new BusinessRuleException("Tài khoản không đủ điều kiện đặt lại mật khẩu.");
            return null;
        }
        // Shared across Forgot/Admin Reset and automatic/manual activation. Authorization/eligibility precede charging.
        budgets.put(purpose == Purpose.ACTIVATION ? AuthenticationRateLimiter.Rule.ACTIVATION_TARGET
                : AuthenticationRateLimiter.Rule.PASSWORD_RESET_TARGET, accountId.toString());
        rateLimiter.admitAll(budgets);
        Instant time = now();
        Duration ttl = purpose == Purpose.ACTIVATION ? activationTtl : resetTtl;
        if (ttl.isNegative() || ttl.isZero() || cooldown.isNegative()) {
            throw new IllegalStateException("Invalid account token duration.");
        }
        AccountActionToken open = em.createQuery("""
                select t from AccountActionToken t where t.account = :account and t.purpose = :purpose
                and t.revokedAt is null and t.consumedAt is null
                """, AccountActionToken.class).setParameter("account", account).setParameter("purpose", purpose)
                .getResultList().stream().findFirst().orElse(null);
        if (open != null) {
            if (open.getExpiresAt().isAfter(time) && time.isBefore(open.getIssuedAt().plus(cooldown))) {
                if (adminReset) adminResetAudit(account, username, reason, "COOLDOWN");
                return null;
            }
            open.setRevokedAt(time);
            em.flush();
        }
        byte[] secret = new byte[32];
        random.nextBytes(secret);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        AccountActionToken token = new AccountActionToken();
        token.setAccount(account);
        token.setPurpose(purpose);
        token.setDigest(digest(raw));
        token.setEmailSnapshot(account.getEmployee().getPersonalEmail());
        token.setIssuedAt(time);
        token.setExpiresAt(time.plus(ttl));
        em.persist(token);
        UserAccount actor = username == null ? null : accounts.findByUsernameIgnoreCase(username).orElse(null);
        audit.record(actor, "ACCOUNT_EMAIL_REQUESTED", "UserAccount", accountId, Map.of(),
                Map.of("purpose", purpose.name(), "requestId", token.getId().toString()), reason);
        if (adminReset) adminResetAudit(account, username, reason, "ISSUED");
        return new Issued(token.getId(), token.getEmailSnapshot(), raw);
    }

    private void adminResetAudit(UserAccount account, String username, String reason, String outcome) {
        UserAccount actor = accounts.findByUsernameIgnoreCase(username).orElseThrow(AuthorizationService::denied);
        audit.record(actor, "ADMIN_PASSWORD_RESET_REQUESTED", "UserAccount", account.getId(),
                Map.of("status", account.getStatus().name()), Map.of("status", account.getStatus().name(), "outcome", outcome), reason);
    }

    private boolean send(Issued issued, Purpose purpose) {
        try {
            if (testSmtpPort <= 0 || !from.endsWith(".test") || !issued.email().endsWith(".test")
                    || frontendUrl.isBlank()) return false;
            URI url = URI.create(frontendUrl);
            if (url.getHost() == null || url.getRawUserInfo() != null || url.getRawQuery() != null || url.getRawFragment() != null) return false;
            boolean loopback = url.getHost().equals("localhost") || url.getHost().equals("127.0.0.1");
            if (!"https".equals(url.getScheme()) && !(loopback && "http".equals(url.getScheme()))) return false;
            String page = purpose == Purpose.ACTIVATION ? "activate" : "reset-password";
            String link = frontendUrl.replaceFirst("/$", "") + "/" + page + "#token=" + issued.secret();
            Properties settings = new Properties();
            settings.setProperty("mail.smtp.connectiontimeout", "2000");
            settings.setProperty("mail.smtp.timeout", "2000");
            Session session = Session.getInstance(settings);
            MimeMessage message = new MimeMessage(session);
            message.setFrom(new InternetAddress(from, true));
            message.setRecipient(Message.RecipientType.TO, new InternetAddress(issued.email(), true));
            message.setSubject(purpose == Purpose.ACTIVATION ? "Kích hoạt tài khoản PeopleBase" : "Đặt lại mật khẩu PeopleBase", "UTF-8");
            message.setText("Mở liên kết một lần để thiết lập mật khẩu PeopleBase:\n" + link, "UTF-8");
            message.saveChanges();
            boolean accepted = false;
            try (Transport transport = session.getTransport("smtp")) {
                transport.connect("127.0.0.1", testSmtpPort, null, null);
                transport.sendMessage(message, message.getAllRecipients());
                accepted = true;
            } catch (MessagingException failure) {
                // A failed QUIT does not undo the SMTP server's acknowledgement of DATA.
                return accepted;
            }
            return true;
        } catch (MessagingException | IllegalArgumentException failure) {
            // Transport exceptions can include the message body and its secret.
            return false;
        }
    }

    private void consume(String raw, String password, Purpose purpose) {
        if (raw == null || !raw.matches("[A-Za-z0-9_-]{43}")) throw invalidToken();
        String digest = digest(raw);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Object[] ids = em.createQuery("""
                    select t.id, t.account.id from AccountActionToken t where t.digest = :digest and t.purpose = :purpose
                    """, Object[].class).setParameter("digest", digest).setParameter("purpose", purpose)
                    .getResultList().stream().findFirst().orElseThrow(AccountProvisioningService::invalidToken);
            UserAccount account = accountService.lockAccount((Long) ids[1]);
            AccountActionToken token = em.find(AccountActionToken.class, ids[0]);
            Instant time = now();
            if (!accepts(account, purpose) || token.getRevokedAt() != null || token.getConsumedAt() != null
                    || !time.isBefore(token.getExpiresAt())
                    || !token.getEmailSnapshot().equals(account.getEmployee().getPersonalEmail())) throw invalidToken();
            accountService.replacePassword(account, password);
            token.setConsumedAt(time);
            if (purpose == Purpose.ACTIVATION) {
                account.setActivatedAt(account.getPasswordChangedAt());
                account.setStatus(AccountStatus.ACTIVE);
            }
            audit.account(account, purpose == Purpose.ACTIVATION ? "ACCOUNT_ACTIVATED" : "PASSWORD_RESET", account);
        });
    }

    private boolean accepts(UserAccount account, Purpose purpose) {
        if (purpose == Purpose.ACTIVATION) return accountService.activationPending(account);
        return account.getEmployee() != null && accountService.eligible(account)
                && account.getStatus() == AccountStatus.ACTIVE;
    }

    private Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    private String digest(String secret) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 unavailable.", failure);
        }
    }

    private static BusinessRuleException invalidToken() {
        return new BusinessRuleException("Liên kết không hợp lệ hoặc đã hết hạn.");
    }

    private record Issued(Long id, String email, String secret) {
    }
}
