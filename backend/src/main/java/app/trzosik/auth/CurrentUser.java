package app.trzosik.auth;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Who is fully logged in. Services use this, not request parameters, to scope data. */
@Component
public class CurrentUser {

    /** The id of the fully authenticated user; throws if the request is not fully logged in. */
    public long id() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null
                && auth.getPrincipal() instanceof AuthPrincipal p
                && AuthSessions.currentStage() == AuthStage.AUTHENTICATED) {
            return p.userId();
        }
        throw new IllegalStateException("No fully authenticated user in this request");
    }
}
