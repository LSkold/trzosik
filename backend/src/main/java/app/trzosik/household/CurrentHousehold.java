package app.trzosik.household;

import app.trzosik.auth.CurrentUser;
import org.springframework.stereotype.Component;

/**
 * The household of the logged-in user. Every service that reads or writes
 * household data takes the id from here, never from the request (CLAUDE.md §8).
 */
@Component
public class CurrentHousehold {

    private final CurrentUser user;
    private final Members members;

    CurrentHousehold(CurrentUser user, Members members) {
        this.user = user;
        this.members = members;
    }

    public long id() {
        return members.find(user.id())
                .orElseThrow(() -> new IllegalStateException("Logged-in user has no household"))
                .householdId();
    }
}
