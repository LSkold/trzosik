package app.trzosik.auth;

import org.springframework.http.HttpStatus;

/** A login or account error with a stable code the frontend maps to Polish text. */
public class AuthException extends RuntimeException {

    public enum Code {
        INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED),
        INVALID_CODE(HttpStatus.UNAUTHORIZED),
        LOCKED(HttpStatus.TOO_MANY_REQUESTS),
        EMAIL_TAKEN(HttpStatus.CONFLICT),
        WEAK_PASSWORD(HttpStatus.BAD_REQUEST),
        PASSWORD_TOO_LONG(HttpStatus.BAD_REQUEST),
        INVALID_INPUT(HttpStatus.BAD_REQUEST),
        SETUP_DONE(HttpStatus.CONFLICT),
        INVITE_INVALID(HttpStatus.GONE);

        final HttpStatus status;

        Code(HttpStatus status) {
            this.status = status;
        }
    }

    private final Code code;

    public AuthException(Code code) {
        super(code.name(), null, false, false);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
