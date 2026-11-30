package app.trzosik.auth;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class AuthUserRepository {

    private static final String COLUMNS =
            "id, email, password_hash, totp_secret_enc, totp_enabled, totp_last_step, failed_attempts, locked_until";

    private final JdbcTemplate jdbc;

    AuthUserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<AuthUser> findByEmail(String normalizedEmail) {
        return one("select " + COLUMNS + " from auth_user where email = ?", normalizedEmail);
    }

    Optional<AuthUser> findById(long id) {
        return one("select " + COLUMNS + " from auth_user where id = ?", id);
    }

    boolean any() {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from auth_user)", Boolean.class));
    }

    boolean emailExists(String normalizedEmail) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from auth_user where email = ?)", Boolean.class, normalizedEmail));
    }

    long insert(String normalizedEmail, String passwordHash) {
        Long id = jdbc.queryForObject(
                "insert into auth_user (email, password_hash) values (?, ?) returning id",
                Long.class, normalizedEmail, passwordHash);
        return id;
    }

    void recordFailure(long id, int maxAttempts, Instant lockUntil) {
        jdbc.update("""
                update auth_user
                   set failed_attempts = failed_attempts + 1,
                       locked_until = case when failed_attempts + 1 >= ? then ? else locked_until end
                 where id = ?""", maxAttempts, Timestamp.from(lockUntil), id);
    }

    /** Clears an expired lock so the user gets a fresh set of attempts. */
    void clearExpiredLock(long id, Instant now) {
        jdbc.update("update auth_user set failed_attempts = 0, locked_until = null where id = ? and locked_until <= ?",
                id, Timestamp.from(now));
    }

    void resetFailures(long id) {
        jdbc.update("update auth_user set failed_attempts = 0, locked_until = null where id = ?", id);
    }

    void savePendingTotpSecret(long id, byte[] secretEnc) {
        jdbc.update("update auth_user set totp_secret_enc = ?, totp_enabled = false, totp_last_step = 0 where id = ?",
                secretEnc, id);
    }

    void enableTotp(long id, long usedStep) {
        jdbc.update("update auth_user set totp_enabled = true, totp_last_step = ? where id = ?", usedStep, id);
    }

    /** Stores the used step only if it is newer, so two parallel requests cannot both use one code. */
    boolean markTotpStepUsed(long id, long step) {
        return jdbc.update("update auth_user set totp_last_step = ? where id = ? and totp_last_step < ?",
                step, id, step) == 1;
    }

    void replaceRecoveryCodes(long userId, List<String> hashes) {
        jdbc.update("delete from recovery_code where user_id = ?", userId);
        jdbc.batchUpdate("insert into recovery_code (user_id, code_hash) values (?, ?)",
                hashes.stream().map(h -> new Object[] {userId, h}).toList());
    }

    boolean useRecoveryCode(long userId, String hash) {
        return jdbc.update("""
                update recovery_code set used_at = now()
                 where user_id = ? and code_hash = ? and used_at is null""", userId, hash) == 1;
    }

    int unusedRecoveryCodes(long userId) {
        Integer n = jdbc.queryForObject(
                "select count(*) from recovery_code where user_id = ? and used_at is null", Integer.class, userId);
        return n == null ? 0 : n;
    }

    private Optional<AuthUser> one(String sql, Object arg) {
        return jdbc.query(sql, AuthUserRepository::map, arg).stream().findFirst();
    }

    private static AuthUser map(ResultSet rs, int row) throws SQLException {
        Timestamp locked = rs.getTimestamp("locked_until");
        return new AuthUser(
                rs.getLong("id"),
                rs.getString("email"),
                rs.getString("password_hash"),
                rs.getBytes("totp_secret_enc"),
                rs.getBoolean("totp_enabled"),
                rs.getLong("totp_last_step"),
                rs.getInt("failed_attempts"),
                locked == null ? null : locked.toInstant());
    }
}
