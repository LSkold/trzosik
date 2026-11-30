package app.trzosik.household;

import app.trzosik.auth.AuthException;
import app.trzosik.auth.AuthException.Code;
import app.trzosik.auth.CurrentUser;
import app.trzosik.auth.UserAccounts;
import app.trzosik.shared.crypto.Hashing;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** First-run setup and invites: the only ways an account comes to exist. */
@Service
class HouseholdService {

    static final Duration INVITE_VALID = Duration.ofHours(48);
    private static final Logger log = LoggerFactory.getLogger(HouseholdService.class);

    private final UserAccounts accounts;
    private final Members members;
    private final CurrentUser currentUser;
    private final CurrentHousehold currentHousehold;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    HouseholdService(UserAccounts accounts, Members members, CurrentUser currentUser,
                     CurrentHousehold currentHousehold, JdbcTemplate jdbc, Clock clock) {
        this.accounts = accounts;
        this.members = members;
        this.currentUser = currentUser;
        this.currentHousehold = currentHousehold;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Creates the household and its first member, only while no account exists. Returns the user id. */
    @Transactional
    long setUp(String householdName, String displayName, String email, String password) {
        // Serializes concurrent setup attempts; released at commit.
        jdbc.queryForObject("select pg_advisory_xact_lock(hashtext('trzosik-setup'))", Object.class);
        if (!accounts.noAccountsYet()) {
            throw new AuthException(Code.SETUP_DONE);
        }
        long userId = accounts.create(email, password);
        long householdId = members.createHousehold(clean(householdName, 60));
        members.add(userId, householdId, clean(displayName, 40));
        log.info("Household {} created with first member {}", householdId, userId);
        return userId;
    }

    /** A one-time link token for the current household. Only its hash is stored. */
    @Transactional
    String createInvite() {
        String token = Hashing.randomToken(32);
        jdbc.update("""
                insert into household_invite (household_id, token_hash, created_by, expires_at)
                values (?, ?, ?, ?)""",
                currentHousehold.id(), Hashing.sha256Hex(token), currentUser.id(),
                Timestamp.from(clock.instant().plus(INVITE_VALID)));
        return token;
    }

    /** The household name for a valid invite, for the "join" screen. */
    String inviteHouseholdName(String token) {
        return jdbc.query("""
                select h.name from household_invite i join household h on h.id = i.household_id
                 where i.token_hash = ? and i.used_at is null and i.expires_at > ?""",
                (rs, n) -> rs.getString(1), Hashing.sha256Hex(token), Timestamp.from(clock.instant()))
                .stream().findFirst().orElseThrow(() -> new AuthException(Code.INVITE_INVALID));
    }

    @Transactional
    long acceptInvite(String token, String displayName, String email, String password) {
        Instant now = clock.instant();
        Long[] row = jdbc.query("""
                select id, household_id from household_invite
                 where token_hash = ? and used_at is null and expires_at > ?
                 for update""",
                (rs, n) -> new Long[] {rs.getLong(1), rs.getLong(2)},
                Hashing.sha256Hex(token == null ? "" : token), Timestamp.from(now))
                .stream().findFirst().orElseThrow(() -> new AuthException(Code.INVITE_INVALID));
        long userId = accounts.create(email, password);
        members.add(userId, row[1], clean(displayName, 40));
        jdbc.update("update household_invite set used_at = ?, used_by = ? where id = ?",
                Timestamp.from(now), userId, row[0]);
        log.info("User {} joined household {} by invite {}", userId, row[1], row[0]);
        return userId;
    }

    private static String clean(String value, int max) {
        String v = value == null ? "" : value.strip();
        if (v.isEmpty() || v.length() > max) {
            throw new AuthException(Code.INVALID_INPUT);
        }
        return v;
    }
}
