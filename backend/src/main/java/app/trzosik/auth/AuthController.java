package app.trzosik.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class AuthController {

    record StateResponse(AuthStage stage, boolean noAccountsYet) {}

    record LoginRequest(String email, String password) {}

    record CodeRequest(String code) {}

    record SetupResponse(String secret, String otpauthUri) {}

    record ConfirmResponse(AuthStage stage, List<String> recoveryCodes) {}

    private final LoginService login;
    private final AuthSessions sessions;
    private final UserAccounts accounts;

    AuthController(LoginService login, AuthSessions sessions, UserAccounts accounts) {
        this.login = login;
        this.sessions = sessions;
        this.accounts = accounts;
    }

    /** Where this browser is in the login flow. Also hands out the XSRF-TOKEN cookie. */
    @GetMapping("/state")
    StateResponse state() {
        AuthStage stage = AuthSessions.currentStage();
        return new StateResponse(stage, stage == AuthStage.ANONYMOUS && accounts.noAccountsYet());
    }

    @PostMapping("/login")
    StateResponse login(@RequestBody LoginRequest body, HttpServletRequest req, HttpServletResponse res) {
        LoginService.PasswordResult result = login.checkPassword(body.email(), body.password());
        sessions.moveTo(result.userId(), result.next(), req, res);
        return new StateResponse(result.next(), false);
    }

    /** TOTP code or recovery code, after the password. */
    @PostMapping("/totp")
    StateResponse totp(@AuthenticationPrincipal AuthPrincipal user, @RequestBody CodeRequest body,
                       HttpServletRequest req, HttpServletResponse res) {
        login.checkSecondFactor(user.userId(), body.code());
        sessions.moveTo(user.userId(), AuthStage.AUTHENTICATED, req, res);
        return new StateResponse(AuthStage.AUTHENTICATED, false);
    }

    @PostMapping("/totp/setup")
    SetupResponse totpSetup(@AuthenticationPrincipal AuthPrincipal user) {
        LoginService.TotpSetup setup = login.startTotpSetup(user.userId());
        return new SetupResponse(setup.secret(), setup.otpauthUri());
    }

    @PostMapping("/totp/confirm")
    ConfirmResponse totpConfirm(@AuthenticationPrincipal AuthPrincipal user, @RequestBody CodeRequest body,
                                HttpServletRequest req, HttpServletResponse res) {
        List<String> codes = login.confirmTotpSetup(user.userId(), body.code());
        sessions.moveTo(user.userId(), AuthStage.AUTHENTICATED, req, res);
        return new ConfirmResponse(AuthStage.AUTHENTICATED, codes);
    }
}
