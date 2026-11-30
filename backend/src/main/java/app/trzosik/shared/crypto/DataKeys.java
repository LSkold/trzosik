package app.trzosik.shared.crypto;

import com.google.crypto.tink.Aead;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.TinkProtoKeysetFormat;
import com.google.crypto.tink.aead.PredefinedAeadParameters;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Envelope encryption (CLAUDE.md §8): named data keys (DEKs), each a Tink
 * AES-256-GCM keyset stored in {@code data_key} wrapped by the KEK. A key is
 * created on first use. Examples: {@code auth-totp}, later {@code household:42}.
 */
@Component
public class DataKeys {

    private final JdbcTemplate jdbc;
    private final Aead kek;
    private final Map<String, Aead> cache = new ConcurrentHashMap<>();

    DataKeys(JdbcTemplate jdbc, @Kek Aead kek) {
        this.jdbc = jdbc;
        this.kek = kek;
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
            byte[] associated = ("data_key:" + name).getBytes(StandardCharsets.UTF_8);
            List<byte[]> rows = jdbc.queryForList("select keyset_enc from data_key where name = ?", byte[].class, name);
            if (rows.isEmpty()) {
                KeysetHandle fresh = KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM);
                byte[] wrapped = TinkProtoKeysetFormat.serializeEncryptedKeyset(fresh, kek, associated);
                jdbc.update("insert into data_key (name, keyset_enc) values (?, ?) on conflict (name) do nothing",
                        name, wrapped);
                rows = jdbc.queryForList("select keyset_enc from data_key where name = ?", byte[].class, name);
            }
            KeysetHandle handle = TinkProtoKeysetFormat.parseEncryptedKeyset(rows.getFirst(), kek, associated);
            return handle.getPrimitive(RegistryConfiguration.get(), Aead.class);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot unwrap data key " + name + ". Is TRZOSIK_KEK the right key?", e);
        }
    }
}
