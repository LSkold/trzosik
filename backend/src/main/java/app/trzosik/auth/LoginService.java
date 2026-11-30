package app.trzosik.auth;

import app.trzosik.auth.AuthException.Code;
import app.trzosik.shared.crypto.DataKeys;
import app.trzosik.shared.crypto.Hashing;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.OptionalLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The steps of logging in. Controllers only move the session between stages. */
@Service
class LoginService {

    static final int MAX_ATTEMPTS = 5;
    static final Duration LOCK = Duration.ofMinutes(15);
    static final String TOTP_KEY = "auth-totp";
    static final String ISSUER = "Trzosik";

    private static final Logger log = LoggerFactory.getLogger(LoginService.class);

    private final AuthUserRepository users;
    private final PasswordEncoder encoder;
    private final DataKeys keys;
    private final Clock clock;
    /** Compared against when the email is unknown, so both cases take the same time. */
    private final String dummyHash;

    LoginService(AuthUserRepository users, PasswordEncoder encoder, DataKeys keys, Clock clock) {
        this.users = users;
        this.encoder = encoder;
        this.keys = keys;
        this.clock = clock;
        this.dummyHash = encoder.encode("not-a-real-password-" + Hashing.randomToken(8));
    }

    record PasswordResult(long userId, AuthStage next) {}

    record TotpSetup(String secret, String otpauthUri) {}

    PasswordResult checkPassword(String email, String password) {
        String normalized;
        try {
            normalized = UserAccounts.normalizeEmail(email);
        } catch (AuthException e) {
            throw new AuthException(Code.INVALID_CREDENTIALS);
        }
        AuthUser user = users.findByEmail(normalized).orElse(null);
        if (user == null) {
            encoder.matches(password == null ? "" : password, dummyHash);
            throw new AuthException(Code.INVALID_CREDENTIALS);
        }
        Instant now = clock.instant();
        user = refreshLock(user, now);
        if (user.lockedAt(now)) {
            throw new AuthException(Code.LOCKED);
        }
        if (password == null || !encoder.matches(password, user.passwordHash())) {
            fail(user, now);
            throw new AuthException(Code.INVALID_CREDENTIALS);
        }
        users.resetFailures(user.id());
        log.info("Password accepted for user {}", user.id());
        return new PasswordResult(user.id(), user.totpEnabled() ? AuthStage.TOTP_REQUIRED : AuthStage.TOTP_SETUP_REQUIRED);
    }

    /** Second step: a TOTP code or one recovery code. */
    @Transactional(noRollbackFor = AuthException.class)
    void checkSecondFactor(long userId, String code) {
        AuthUser user = users.findById(userId).orElseThrow(() -> new AuthException(Code.INVALID_CREDENTIALS));
        Instant now = clock.instant();
        user = refreshLock(user, now);
        if (user.lockedAt(now)) {
            throw new AuthException(Code.LOCKED);
        }
        if (!user.totpEnabled()) {
            throw new AuthException(Code.INVALID_CODE);
        }
        String input = code == null ? "" : code.replaceAll("\\s", "");
        boolean ok;
        if (RecoveryCodes.looksLikeRecoveryCode(input)) {
            ok = users.useRecoveryCode(userId, RecoveryCodes.hash(input));
            if (ok) {
                log.info("Recovery code used by user {}, {} left", userId, users.unusedRecoveryCodes(userId));
            }
        } else {
            OptionalLong step = Totp.verify(secretOf(user), input, now.getEpochSecond(), user.totpLastStep());
            ok = step.isPresent() && users.markTotpStepUsed(userId, step.getAsLong());
        }
        if (!ok) {
            fail(user, now);
            throw new AuthException(Code.INVALID_CODE);
        }
        users.resetFailures(userId);
    }

    /** Creates (or replaces) a pending TOTP secret for an account that has no 2FA yet. */
    TotpSetup startTotpSetup(long userId) {
        AuthUser user = users.findById(userId).orElseThrow();
        if (user.totpEnabled()) {
            throw new AuthException(Code.INVALID_INPUT);
        }
        byte[] secret = Totp.newSecret(Hashing.random());
        users.savePendingTotpSecret(userId, keys.encrypt(TOTP_KEY, secret, context(userId)));
        String base32 = Totp.base32(secret);
        String label = URLEncoder.encode(ISSUER + ":" + user.email(), StandardCharsets.UTF_8).replace("+", "%20");
        String uri = "otpauth://totp/" + label + "?secret=" + base32 + "&issuer=" + ISSUER
                + "&algorithm=SHA1&digits=" + Totp.DIGITS + "&period=" + Totp.PERIOD_SECONDS;
        return new TotpSetup(base32, uri);
    }

    /** Turns 2FA on once the user proves the app shows the right code. Returns fresh recovery codes. */
    @Transactional(noRollbackFor = AuthException.class)
    List<String> confirmTotpSetup(long userId, String code) {
        AuthUser user = users.findById(userId).orElseThrow();
        Instant now = clock.instant();
        user = refreshLock(user, now);
        if (user.lockedAt(now)) {
            throw new AuthException(Code.LOCKED);
        }
        if (user.totpEnabled() || user.totpSecretEnc() == null) {
            throw new AuthException(Code.INVALID_CODE);
        }
        OptionalLong step = Totp.verify(secretOf(user), code == null ? "" : code.trim(), now.getEpochSecond(), 0);
        if (step.isEmpty()) {
            fail(user, now);
            throw new AuthException(Code.INVALID_CODE);
        }
        users.enableTotp(userId, step.getAsLong());
        users.resetFailures(userId);
        List<String> codes = RecoveryCodes.generate();
        users.replaceRecoveryCodes(userId, codes.stream().map(RecoveryCodes::hash).toList());
        log.info("2FA enabled for user {}", userId);
        return codes;
    }

    private byte[] secretOf(AuthUser user) {
        return keys.decrypt(TOTP_KEY, user.totpSecretEnc(), context(user.id()));
    }

    private static String context(long userId) {
        return "auth_user:" + userId + ":totp";
    }

    private AuthUser refreshLock(AuthUser user, Instant now) {
        if (user.lockedUntil() != null && !user.lockedAt(now)) {
            users.clearExpiredLock(user.id(), now);
            return users.findById(user.id()).orElseThrow();
        }
        return user;
    }

    private void fail(AuthUser user, Instant now) {
        users.recordFailure(user.id(), MAX_ATTEMPTS, now.plus(LOCK));
        if (user.failedAttempts() + 1 >= MAX_ATTEMPTS) {
            log.warn("User {} locked for {} minutes after {} failed attempts", user.id(), LOCK.toMinutes(), MAX_ATTEMPTS);
        } else {
            log.info("Failed login step for user {}", user.id());
        }
    }
}
