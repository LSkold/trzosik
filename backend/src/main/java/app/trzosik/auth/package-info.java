/**
 * Generic login: email + password, TOTP 2FA, recovery codes, lockout and
 * server-side sessions. It knows nothing about households or money, so it can
 * be copied to other apps (e.g. Liberio). App-specific profiles live elsewhere
 * and reference {@code auth_user.id}; they use {@link app.trzosik.auth.UserAccounts}
 * to create accounts and {@link app.trzosik.auth.CurrentUser} to read who is logged in.
 *
 * <p>Logging rule: user IDs and counts only. Never emails, codes or passwords.
 */
package app.trzosik.auth;
