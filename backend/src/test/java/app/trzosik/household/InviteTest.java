package app.trzosik.household;

import static org.assertj.core.api.Assertions.assertThat;

import app.trzosik.Browser;
import app.trzosik.Browser.Response;
import app.trzosik.IntegrationTest;
import app.trzosik.auth.TotpCodes;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class InviteTest extends IntegrationTest {

    static final String PASSWORD = "Testowe-Haslo-123";

    @Autowired
    MockMvc mvc;

    Browser loggedInFirstMember() throws Exception {
        Browser b = new Browser(mvc);
        b.post("/api/setup", Map.of("householdName", "Dom Testowy", "displayName", "Jan",
                "email", "jan@example.test", "password", PASSWORD));
        finish2fa(b);
        return b;
    }

    void finish2fa(Browser b) throws Exception {
        String secret = b.post("/api/auth/totp/setup", null).body().get("secret").asText();
        assertThat(b.post("/api/auth/totp/confirm", Map.of("code", TotpCodes.at(secret, clock.instant()))).status())
                .isEqualTo(200);
    }

    @Test
    void invitedPersonJoinsTheSameHousehold() throws Exception {
        Browser jan = loggedInFirstMember();
        String token = jan.post("/api/household/invites", null).body().get("token").asText();

        Browser anna = new Browser(mvc);
        Response info = anna.get("/api/invites/" + token);
        assertThat(info.body().get("householdName").asText()).isEqualTo("Dom Testowy");

        Response accept = anna.post("/api/invites/accept", Map.of("token", token, "displayName", "Anna",
                "email", "anna@example.test", "password", PASSWORD));
        assertThat(accept.status()).isEqualTo(200);
        finish2fa(anna);

        assertThat(anna.get("/api/me").body().get("householdName").asText()).isEqualTo("Dom Testowy");
        Long households = jdbc.queryForObject("select count(distinct household_id) from app_user", Long.class);
        assertThat(households).isEqualTo(1);
    }

    @Test
    void anInviteWorksOnceAndExpiresAfter48Hours() throws Exception {
        Browser jan = loggedInFirstMember();
        String used = jan.post("/api/household/invites", null).body().get("token").asText();
        String stale = jan.post("/api/household/invites", null).body().get("token").asText();

        new Browser(mvc).post("/api/invites/accept", Map.of("token", used, "displayName", "Anna",
                "email", "anna@example.test", "password", PASSWORD));
        Response second = new Browser(mvc).post("/api/invites/accept", Map.of("token", used, "displayName", "Ktoś",
                "email", "ktos@example.test", "password", PASSWORD));
        assertThat(second.status()).isEqualTo(410);

        clock.advance(Duration.ofHours(48).plusMinutes(1));
        assertThat(new Browser(mvc).get("/api/invites/" + stale).status()).isEqualTo(410);
        assertThat(jdbc.queryForObject("select count(*) from household_invite where token_hash = ?",
                Integer.class, stale)).as("only the hash is stored").isZero();
    }

    @Test
    void onlyFullyLoggedInMembersCanInvite() throws Exception {
        Browser b = new Browser(mvc);
        assertThat(b.post("/api/household/invites", null).status()).isEqualTo(401);
        b.post("/api/setup", Map.of("householdName", "Dom", "displayName", "Jan",
                "email", "jan@example.test", "password", PASSWORD));
        assertThat(b.post("/api/household/invites", null).status()).as("before 2FA").isEqualTo(403);
    }
}
