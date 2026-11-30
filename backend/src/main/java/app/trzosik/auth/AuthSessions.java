package app.trzosik.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

/**
 * Moves the current browser session to a login stage. Every move gets a new
 * session id (no session fixation). Other modules call {@link #startTotpSetup}
 * right after they create an account.
 */
@Component
public class AuthSessions {

    private final SecurityContextRepository repository;

    AuthSessions(SecurityContextRepository repository) {
        this.repository = repository;
    }

    /** Logs a just-created account in at the "set up 2FA" stage. */
    public void startTotpSetup(long userId, HttpServletRequest request, HttpServletResponse response) {
        moveTo(userId, AuthStage.TOTP_SETUP_REQUIRED, request, response);
    }

    void moveTo(long userId, AuthStage stage, HttpServletRequest request, HttpServletResponse response) {
        request.getSession(true);
        request.changeSessionId();
        Authentication auth = UsernamePasswordAuthenticationToken.authenticated(
                new AuthPrincipal(userId), null, List.of(new SimpleGrantedAuthority(stage.name())));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        repository.saveContext(context, request, response);
    }

    static AuthStage currentStage() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthPrincipal)) {
            return AuthStage.ANONYMOUS;
        }
        return auth.getAuthorities().stream()
                .map(a -> AuthStage.valueOf(a.getAuthority()))
                .findFirst()
                .orElse(AuthStage.ANONYMOUS);
    }
}
