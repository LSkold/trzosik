package app.trzosik.auth;

import static org.assertj.core.api.Assertions.assertThat;

import app.trzosik.Browser;
import app.trzosik.Browser.Response;
import app.trzosik.IntegrationTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class AuthFlowTest extends IntegrationTest {

    static final String EMAIL = "jan.testowy@example.test";
    static final String PASSWORD = "Testowe-Haslo-123";

    @Autowired
    MockMvc mvc;

    Browser browser() {
        return new Browser(mvc);
    }

    /** First-run setup, then 2FA; returns the TOTP secret (base32). */
    String setUpFirstAccount(Browser b) throws Exception {
        Response setup = b.post("/api/setup", Map.of(
                "householdName", "Dom Testowy", "displayName", "Jan", "email", EMAIL, "password", PASSWORD));
        assertThat(setup.status()).isEqualTo(200);
        return enable2fa(b).secret;
    }

    record Enabled(String secret, List<String> recoveryCodes) {}

    Enabled enable2fa(Browser b) throws Exception {
        Response totp = b.post("/api/auth/totp/setup", null);
        assertThat(totp.status()).isEqualTo(200);
        String secret = totp.body().get("secret").asText();
        Response confirm = b.post("/api/auth/totp/confirm", Map.of("code", TotpCodes.at(secret, clock.instant())));
        assertThat(confirm.status()).isEqualTo(200);
        List<String> codes = new ArrayList<>();
        confirm.body().get("recoveryCodes").forEach(n -> codes.add(n.asText()));
        clock.advance(Duration.ofSeconds(30)); // next code is a new step
        return new Enabled(secret, codes);
    }

    @Test
    void freshInstallAsksForSetup() throws Exception {
        Response state = browser().get("/api/auth/state");
        assertThat(state.body().get("stage").asText()).isEqualTo("ANONYMOUS");
        assertThat(state.body().get("noAccountsYet").asBoolean()).isTrue();
    }

    @Test
    void apiNeedsLoginButStatusAndHealthDoNot() throws Exception {
        assertThat(browser().get("/api/me").status()).isEqualTo(401);
        assertThat(browser().get("/api/status").status()).isEqualTo(200);
    }

    @Test
    void setupThenPasswordAndTotpGiveAFullSession() throws Exception {
        String secret = setUpFirstAccount(browser());

        Browser phone = browser();
        Response login = phone.post("/api/auth/login", Map.of("email", "  Jan.Testowy@Example.test ", "password", PASSWORD));
        assertThat(login.status()).isEqualTo(200);
        assertThat(login.body().get("stage").asText()).isEqualTo("TOTP_REQUIRED");
        assertThat(phone.get("/api/me").status()).as("password alone is not enough").isEqualTo(403);

        Response code = phone.post("/api/auth/totp", Map.of("code", TotpCodes.at(secret, clock.instant())));
        assertThat(code.status()).isEqualTo(200);

        Response me = phone.get("/api/me");
        assertThat(me.status()).isEqualTo(200);
        assertThat(me.body().get("displayName").asText()).isEqualTo("Jan");
        assertThat(me.body().get("householdName").asText()).isEqualTo("Dom Testowy");
        assertThat(phone.get("/api/auth/state").body().get("stage").asText()).isEqualTo("AUTHENTICATED");
    }

    @Test
    void sessionCookieIsLockedDownAndLastsThirtyDays() throws Exception {
        Browser b = browser();
        setUpFirstAccount(b);
        String header = String.join("\n", b.get("/api/me").raw().getHeaders("Set-Cookie"));
        assertThat(header).contains("TRZOSIK_SESSION=", "Secure", "HttpOnly", "SameSite=Strict", "Max-Age=2592000");
    }

    @Test
    void setupCannotRunTwice() throws Exception {
        setUpFirstAccount(browser());
        Response again = browser().post("/api/setup", Map.of(
                "householdName", "Obcy", "displayName", "X", "email", "obcy@example.test", "password", PASSWORD));
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.error()).isEqualTo("SETUP_DONE");
        assertThat(browser().get("/api/auth/state").body().get("noAccountsYet").asBoolean()).isFalse();
    }

    @Test
    void newAccountCannotSkip2faSetup() throws Exception {
        Browser b = browser();
        b.post("/api/setup", Map.of(
                "householdName", "Dom", "displayName", "Jan", "email", EMAIL, "password", PASSWORD));
        assertThat(b.get("/api/me").status()).isEqualTo(403);
        assertThat(b.post("/api/auth/totp", Map.of("code", "123456")).status()).isEqualTo(403);

        // Leaving and logging in again still lands on 2FA setup.
        Browser other = browser();
        Response login = other.post("/api/auth/login", Map.of("email", EMAIL, "password", PASSWORD));
        assertThat(login.body().get("stage").asText()).isEqualTo("TOTP_SETUP_REQUIRED");
    }

    @Test
    void wrongPasswordAndUnknownEmailLookTheSame() throws Exception {
        setUpFirstAccount(browser());
        Response wrong = browser().post("/api/auth/login", Map.of("email", EMAIL, "password", "zle-haslo-123456"));
        Response unknown = browser().post("/api/auth/login", Map.of("email", "nikt@example.test", "password", PASSWORD));
        assertThat(wrong.status()).isEqualTo(401);
        assertThat(unknown.status()).isEqualTo(401);
        assertThat(wrong.error()).isEqualTo(unknown.error()).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void fiveFailuresLockTheAccountForFifteenMinutes() throws Exception {
        setUpFirstAccount(browser());
        for (int i = 0; i < 5; i++) {
            browser().post("/api/auth/login", Map.of("email", EMAIL, "password", "zle-haslo-123456"));
        }
        Response locked = browser().post("/api/auth/login", Map.of("email", EMAIL, "password", PASSWORD));
        assertThat(locked.status()).isEqualTo(429);
        assertThat(locked.error()).isEqualTo("LOCKED");

        clock.advance(Duration.ofMinutes(15).plusSeconds(1));
        Response after = browser().post("/api/auth/login", Map.of("email", EMAIL, "password", PASSWORD));
        assertThat(after.status()).isEqualTo(200);
    }

    @Test
    void wrongTotpCodesCountTowardsTheLock() throws Exception {
        String secret = setUpFirstAccount(browser());
        Browser b = browser();
        b.post("/api/auth/login", Map.of("email", EMAIL, "password", PASSWORD));
        for (int i = 0; i < 5; i++) {
            assertThat(b.post("/api/auth/totp", Map.of("code", "000000")).error()).isIn("INVALID_CODE", "LOCKED");
        }
        Response right = b.post("/api/auth/totp", Map.of("code", TotpCodes.at(secret, clock.instant())));
        assertThat(right.error()).isEqualTo("LOCKED");
    }

    @Test
    void aTotpCodeWorksOnlyOnce() throws Exception {
        String secret = setUpFirstAccount(browser());
        String code = TotpCodes.at(secret, clock.instant());

        Browser first = browser();
        first.post("/api/auth/login", Map.of("email", EMAIL, "password", PASSWORD));
        assertThat(first.post("/api/auth/totp", Map.of("code", code)).status()).isEqualTo(200);

        Browser second = browser();
        second.post("/api/auth/login", Map.of("email", EMAIL, "password", PASSWORD));
        assertThat(second.post("/api/auth/totp", Map.of("code", code)).error()).isEqualTo("INVALID_CODE");
    }

    @Test
    void recoveryCodeReplacesTheTotpOnce() throws Exception {
        Browser setup = browser();
        setup.post("/api/setup", Map.of(
                "householdName", "Dom", "displayName", "Jan", "email", EMAIL, "password", PASSWORD));
        Enabled enabled = enable2fa(setup);
        assertThat(enabled.recoveryCodes()).hasSize(10);
        String recovery = enabled.recoveryCodes().getFirst().toLowerCase();

        Browser b = browser();
        b.post("/api/auth/login", Map.of("email", EMAIL, "password", PASSWORD));
        assertThat(b.post("/api/auth/totp", Map.of("code", recovery)).status()).isEqualTo(200);

        Browser again = browser();
        again.post("/api/auth/login", Map.of("email", EMAIL, "password", PASSWORD));
        assertThat(again.post("/api/auth/totp", Map.of("code", recovery)).error()).isEqualTo("INVALID_CODE");
        Integer stored = jdbc.queryForObject("select count(*) from recovery_code where code_hash = ?",
                Integer.class, recovery);
        assertThat(stored).as("codes are stored hashed").isZero();
    }

    @Test
    void totpSecretIsEncryptedAtRest() throws Exception {
        String secret = setUpFirstAccount(browser());
        byte[] stored = jdbc.queryForObject("select totp_secret_enc from auth_user", byte[].class);
        assertThat(new String(stored, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain(secret);
        assertThat(stored.length).isGreaterThan(20);
    }

    @Test
    void postsWithoutTheCsrfHeaderAreRejected() throws Exception {
        setUpFirstAccount(browser());
        Browser b = browser().withoutCsrfHeader();
        b.get("/api/auth/state");
        assertThat(b.post("/api/auth/login", Map.of("email", EMAIL, "password", PASSWORD)).status()).isEqualTo(403);
    }

    @Test
    void loginChangesTheSessionIdAndLogoutEndsIt() throws Exception {
        String secret = setUpFirstAccount(browser());
        Browser b = browser();
        b.get("/api/auth/state");
        b.post("/api/auth/login", Map.of("email", EMAIL, "password", PASSWORD));
        String afterPassword = b.cookie("TRZOSIK_SESSION").getValue();
        b.post("/api/auth/totp", Map.of("code", TotpCodes.at(secret, clock.instant())));
        assertThat(b.cookie("TRZOSIK_SESSION").getValue()).isNotEqualTo(afterPassword);

        assertThat(b.post("/api/auth/logout", null).status()).isEqualTo(204);
        assertThat(b.get("/api/me").status()).isEqualTo(401);
    }

    @Test
    void sessionsAreStoredInPostgresUnderTheUserIdNotTheEmail() throws Exception {
        setUpFirstAccount(browser());
        List<String> principals = jdbc.queryForList(
                "select principal_name from spring_session where principal_name is not null", String.class);
        assertThat(principals).isNotEmpty().allMatch(p -> p.matches("\\d+"));
    }

    @Test
    void weakPasswordsAreRefused() throws Exception {
        Response r = browser().post("/api/setup", Map.of(
                "householdName", "Dom", "displayName", "Jan", "email", EMAIL, "password", "krotkie"));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.error()).isEqualTo("WEAK_PASSWORD");
        Response tooLong = browser().post("/api/setup", Map.of(
                "householdName", "Dom", "displayName", "Jan", "email", EMAIL, "password", "ż".repeat(40)));
        assertThat(tooLong.error()).isEqualTo("PASSWORD_TOO_LONG");
    }
}
