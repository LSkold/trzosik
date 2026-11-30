package app.trzosik.auth;

import java.io.Serializable;
import org.springframework.security.core.AuthenticatedPrincipal;

/** The logged-in account. Its name is the numeric id, so sessions never hold an email. */
public record AuthPrincipal(long userId) implements AuthenticatedPrincipal, Serializable {

    @Override
    public String getName() {
        return Long.toString(userId);
    }
}
