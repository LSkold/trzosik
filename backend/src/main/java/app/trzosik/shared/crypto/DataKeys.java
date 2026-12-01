package app.trzosik.shared.crypto;

import com.google.crypto.tink.Aead;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.TinkProtoKeysetFormat;
import com.google.crypto.tink.Mac;
import com.google.crypto.tink.Parameters;
import com.google.crypto.tink.aead.PredefinedAeadParameters;
import com.google.crypto.tink.mac.HmacParameters;
import com.google.crypto.tink.mac.MacConfig;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Envelope encryption (CLAUDE.md §8): named data keys (DEKs), each a Tink
 * AES-256-GCM keyset stored in {@code data_key} wrapped by the KEK. A key is
 * created on first use. Examples: {@code auth-totp}, {@code household:42}.
 * HMAC keys (for account numbers, counterparties and dedup keys) live in the
 * same table under their own names, e.g. {@code household:42:hmac}.
 */
@Component
public class DataKeys {

    private final JdbcTemplate jdbc;
    private final Aead kek;
    private final Map<String, Aead> cache = new ConcurrentHashMap<>();
    private final Map<String, Mac> macs = new ConcurrentHashMap<>();

    private final TransactionTemplate ownTransaction;

    DataKeys(JdbcTemplate jdbc, @Kek Aead kek, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.kek = kek;
        // A new key is stored in its own transaction: if the caller's transaction
        // rolls back, the key (already cached and used) must still be saved.
        this.ownTransaction = new TransactionTemplate(transactions);
        this.ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** A deterministic HMAC-SHA256 (32 bytes, no Tink prefix) of {@code data} under the named key. */
    public byte[] hmac(String keyName, byte[] data) {
        try {
            return macs.computeIfAbsent(keyName, this::loadMac).computeMac(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC failed for key " + keyName, e);
        }
    }

    public byte[] hmac(String keyName, String data) {
        return hmac(keyName, data.getBytes(StandardCharsets.UTF_8));
    }

    /** Encrypts {@code plaintext}; {@code context} binds the ciphertext to its row (e.g. "user:7"). */
    public byte[] encrypt(String keyName, byte[] plaintext, String context) {
        try {
            return aead(keyName).encrypt(plaintext, context.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Encryption failed for key " + keyName, e);
        }
    }

    public byte[] decrypt(String keyName, byte[] ciphertext, String context) {
        try {
            return aead(keyName).decrypt(ciphertext, context.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Decryption failed for key " + keyName, e);
        }
    }

    private Aead aead(String name) {
        return cache.computeIfAbsent(name, this::load);
    }

    private Aead load(String name) {
        try {
            return keyset(name, PredefinedAeadParameters.AES256_GCM).getPrimitive(RegistryConfiguration.get(), Aead.class);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot unwrap data key " + name + ". Is TRZOSIK_KEK the right key?", e);
        }
    }

    private Mac loadMac(String name) {
        try {
            MacConfig.register();
            HmacParameters params = HmacParameters.builder()
                    .setKeySizeBytes(32)
                    .setTagSizeBytes(32)
                    .setHashType(HmacParameters.HashType.SHA256)
                    .setVariant(HmacParameters.Variant.NO_PREFIX)
                    .build();
            return keyset(name, params).getPrimitive(RegistryConfiguration.get(), Mac.class);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot unwrap HMAC key " + name + ". Is TRZOSIK_KEK the right key?", e);
        }
    }

    /** Loads the named keyset, creating and storing it (wrapped by the KEK) on first use. */
    private KeysetHandle keyset(String name, Parameters fresh) throws GeneralSecurityException {
        byte[] associated = ("data_key:" + name).getBytes(StandardCharsets.UTF_8);
        byte[] stored = ownTransaction.execute(status -> find(name));
        if (stored == null) {
            byte[] wrapped = TinkProtoKeysetFormat.serializeEncryptedKeyset(
                    KeysetHandle.generateNew(fresh), kek, associated);
            stored = ownTransaction.execute(status -> {
                jdbc.update("insert into data_key (name, keyset_enc) values (?, ?) on conflict (name) do nothing",
                        name, wrapped);
                return find(name);
            });
        }
        return TinkProtoKeysetFormat.parseEncryptedKeyset(stored, kek, associated);
    }

    private byte[] find(String name) {
        return jdbc.queryForList("select keyset_enc from data_key where name = ?", byte[].class, name)
                .stream().findFirst().orElse(null);
    }
}
