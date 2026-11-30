package app.trzosik.auth;

/**
 * Where a browser session is in the login flow. Each stage except
 * {@link #ANONYMOUS} is also a Spring Security authority.
 */
public enum AuthStage {
    /** No session or not logged in. */
    ANONYMOUS,
    /** Password checked; the TOTP or a recovery code is still needed. */
    TOTP_REQUIRED,
    /** Password checked (or account just created); 2FA must be set up first. */
    TOTP_SETUP_REQUIRED,
    /** Fully logged in. */
    AUTHENTICATED
}
