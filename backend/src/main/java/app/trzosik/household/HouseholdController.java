package app.trzosik.household;

import app.trzosik.auth.AuthSessions;
import app.trzosik.auth.CurrentUser;
import app.trzosik.auth.UserAccounts;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class HouseholdController {

    record SetupRequest(String householdName, String displayName, String email, String password) {}

    record AcceptRequest(String token, String displayName, String email, String password) {}

    record InviteResponse(String token) {}

    record InviteInfo(String householdName) {}

    record Me(String displayName, String email, String householdName) {}

    private final HouseholdService households;
    private final Members members;
    private final CurrentUser currentUser;
    private final UserAccounts accounts;
    private final AuthSessions sessions;

    HouseholdController(HouseholdService households, Members members, CurrentUser currentUser,
                        UserAccounts accounts, AuthSessions sessions) {
        this.households = households;
        this.members = members;
        this.currentUser = currentUser;
        this.accounts = accounts;
        this.sessions = sessions;
    }

    @PostMapping("/api/setup")
    void setUp(@RequestBody SetupRequest body, HttpServletRequest req, HttpServletResponse res) {
        long userId = households.setUp(body.householdName(), body.displayName(), body.email(), body.password());
        sessions.startTotpSetup(userId, req, res);
    }

    @PostMapping("/api/household/invites")
    InviteResponse invite() {
        return new InviteResponse(households.createInvite());
    }

    @GetMapping("/api/invites/{token}")
    InviteInfo inviteInfo(@PathVariable String token) {
        return new InviteInfo(households.inviteHouseholdName(token));
    }

    @PostMapping("/api/invites/accept")
    void accept(@RequestBody AcceptRequest body, HttpServletRequest req, HttpServletResponse res) {
        long userId = households.acceptInvite(body.token(), body.displayName(), body.email(), body.password());
        sessions.startTotpSetup(userId, req, res);
    }

    @GetMapping("/api/me")
    Me me() {
        long userId = currentUser.id();
        Members.Member m = members.find(userId).orElseThrow();
        return new Me(m.displayName(), accounts.emailOf(userId), m.householdName());
    }
}
