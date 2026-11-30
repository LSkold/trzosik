package app.trzosik.auth;

import app.trzosik.auth.AuthException.Code;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** Public API for other modules: create accounts and check whether any exist. */
@Service
public class UserAccounts {

    static final int MIN_PASSWORD_CHARS = 12;
    /** BCrypt reads at most 72 bytes; longer passwords are refused instead of silently cut. */
    static final int MAX_PASSWORD_BYTES = 72;

    private final AuthUserRepository users;
    private final PasswordEncoder encoder;

    UserAccounts(AuthUserRepository users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
    }

    /** True until the very first account is created. */
    public boolean noAccountsYet() {
        return !users.any();
    }

    /** Creates an account without 2FA; the first login must set it up. Returns the new user id. */
    public long create(String email, String password) {
        String normalized = normalizeEmail(email);
        checkPassword(password);
        if (users.emailExists(normalized)) {
            throw new AuthException(Code.EMAIL_TAKEN);
        }
        return users.insert(normalized, encoder.encode(password));
    }

    public String emailOf(long userId) {
        return users.findById(userId).map(AuthUser::email).orElseThrow();
    }

    static String normalizeEmail(String email) {
        if (email == null) {
            throw new AuthException(Code.INVALID_INPUT);
        }
        String e = email.trim().toLowerCase(Locale.ROOT);
        int at = e.indexOf('@');
        if (e.length() > 254 || at < 1 || at != e.lastIndexOf('@') || at == e.length() - 1 || e.contains(" ")) {
            throw new AuthException(Code.INVALID_INPUT);
        }
        return e;
    }

    static void checkPassword(String password) {
        if (password == null || password.codePointCount(0, password.length()) < MIN_PASSWORD_CHARS) {
            throw new AuthException(Code.WEAK_PASSWORD);
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new AuthException(Code.PASSWORD_TOO_LONG);
        }
    }
}
