package app.trzosik.category;

/** The fixed categories, with the ids seeded in V5__categories_and_merchants.sql. */
public enum CategoryCode {
    GROCERIES(1),
    ONLINE(2),
    EATING_OUT(3),
    TRANSPORT(4),
    HOME(5),
    HEALTH(6),
    KIDS(7),
    CLOTHES(8),
    FUN(9),
    SUBSCRIPTIONS(10),
    LOANS(11),
    OTHER(12),
    INCOME(13),
    UNCATEGORIZED(14);

    public final long id;

    CategoryCode(long id) {
        this.id = id;
    }
}
