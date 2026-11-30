package app.trzosik.auth;

import java.time.Instant;

/** A row of {@code auth_user}. Package-private on purpose: other modules use ids. */
record AuthUser(
        long id,
        String email,
        String passwordHash,
        byte[] totpSecretEnc,
        boolean totpEnabled,
        long totpLastStep,
        int failedAttempts,
        Instant lockedUntil) {

    boolean lockedAt(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }
}
