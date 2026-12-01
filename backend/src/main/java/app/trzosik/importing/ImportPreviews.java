package app.trzosik.importing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Parsed files waiting for "Importuj". Kept only in memory for 15 minutes:
 * the uploaded file is never written anywhere (CLAUDE.md §5), and a restart
 * simply means choosing the file again.
 */
@Component
class ImportPreviews {

    static final Duration VALID = Duration.ofMinutes(15);
    static final int MAX_PER_HOUSEHOLD = 3;

    record Pending(long householdId, long userId, String sha256, ParsedStatement statement, Instant expiresAt) {}

    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    private final Clock clock;

    ImportPreviews(Clock clock) {
        this.clock = clock;
    }

    void put(String token, long householdId, long userId, String sha256, ParsedStatement statement) {
        dropExpired();
        // Keep memory bounded: a household holds at most a few previews.
        pending.entrySet().stream()
                .filter(e -> e.getValue().householdId() == householdId)
                .sorted(Map.Entry.comparingByValue((a, b) -> a.expiresAt().compareTo(b.expiresAt())))
                .limit(Math.max(0, pending.values().stream().filter(p -> p.householdId() == householdId).count()
                        - (MAX_PER_HOUSEHOLD - 1)))
                .map(Map.Entry::getKey)
                .toList()
                .forEach(pending::remove);
        pending.put(token, new Pending(householdId, userId, sha256, statement, clock.instant().plus(VALID)));
    }

    /** Removes and returns the preview, only for the household that made it. */
    Optional<Pending> take(String token, long householdId) {
        dropExpired();
        Pending p = pending.get(token);
        if (p == null || p.householdId() != householdId) {
            return Optional.empty();
        }
        return Optional.ofNullable(pending.remove(token));
    }

    private void dropExpired() {
        Instant now = clock.instant();
        for (Iterator<Pending> it = pending.values().iterator(); it.hasNext(); ) {
            if (!it.next().expiresAt().isAfter(now)) {
                it.remove();
            }
        }
    }
}
