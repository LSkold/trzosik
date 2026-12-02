package app.trzosik.transaction;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.trzosik.IntegrationTest;
import app.trzosik.transaction.Transactions.NewTransaction;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class TransactionsTest extends IntegrationTest {

    @Autowired
    Transactions transactions;

    @Test
    void aFailedInsertDoesNotCarryRowValuesIntoTheError() {
        // No such account or batch: the insert fails on a foreign key.
        NewTransaction row = new NewTransaction(999, LocalDate.of(2026, 11, 3), -123456, "PLN",
                null, new byte[] {1}, null, null, new byte[] {2}, null, null, null);

        assertThatThrownBy(() -> transactions.insertNew(999, 999, List.of(row)))
                .isInstanceOf(IllegalStateException.class)
                .hasNoCause()
                .message().doesNotContain("123456", "2026-11-03");
    }
}
