package app.trzosik.household;

import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** {@code app_user}: the trzosik profile of a login account (same id as {@code auth_user}). */
@Repository
class Members {

    record Member(long userId, long householdId, String displayName, String householdName) {}

    private final JdbcTemplate jdbc;

    Members(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    long createHousehold(String name) {
        return jdbc.queryForObject("insert into household (name) values (?) returning id", Long.class, name);
    }

    void add(long userId, long householdId, String displayName) {
        jdbc.update("insert into app_user (id, household_id, display_name) values (?, ?, ?)",
                userId, householdId, displayName);
    }

    Optional<Member> find(long userId) {
        return jdbc.query("""
                select u.id, u.household_id, u.display_name, h.name
                  from app_user u join household h on h.id = u.household_id
                 where u.id = ?""",
                (rs, i) -> new Member(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4)),
                userId).stream().findFirst();
    }
}
