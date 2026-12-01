package app.trzosik.shared.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.trzosik.IntegrationTest;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class DataKeysTest extends IntegrationTest {

    @Autowired
    DataKeys keys;

    @Autowired
    PlatformTransactionManager transactions;

    @Test
    void aNewKeyIsSavedEvenIfTheCallersTransactionRollsBack() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            keys.encrypt("rollback-key", "x".getBytes(StandardCharsets.UTF_8), "row:1");
            keys.hmac("rollback-key:hmac", "x");
            status.setRollbackOnly();
        });

        assertThat(jdbc.queryForObject(
                "select count(*) from data_key where name in ('rollback-key', 'rollback-key:hmac')", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void storesOnlyAWrappedKeyAndBindsCiphertextToItsContext() {
        byte[] ct = keys.encrypt("test-key", "hello".getBytes(StandardCharsets.UTF_8), "row:1");

        assertThat(new String(keys.decrypt("test-key", ct, "row:1"), StandardCharsets.UTF_8)).isEqualTo("hello");
        assertThatThrownBy(() -> keys.decrypt("test-key", ct, "row:2")).isInstanceOf(IllegalStateException.class);
        byte[] stored = jdbc.queryForObject("select keyset_enc from data_key where name = 'test-key'", byte[].class);
        assertThat(stored).isNotEmpty();
    }
}
