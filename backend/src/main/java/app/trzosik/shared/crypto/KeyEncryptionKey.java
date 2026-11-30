package app.trzosik.shared.crypto;

import com.google.crypto.tink.Aead;
import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.aead.AeadConfig;
import com.google.crypto.tink.aead.AesGcmKey;
import com.google.crypto.tink.aead.AesGcmParameters;
import com.google.crypto.tink.util.SecretBytes;
import java.security.GeneralSecurityException;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The key-encryption key (KEK, CLAUDE.md §8). It comes from the environment
 * ({@code TRZOSIK_KEK}: 32 random bytes, base64), never from the database,
 * and only wraps the data keys in {@link DataKeys}.
 */
@Configuration(proxyBeanMethods = false)
class KeyEncryptionKey {

    static final String MISSING = "TRZOSIK_KEK is missing or invalid: expected 32 random bytes in base64 (deploy/SETUP.md).";

    @Bean
    @Kek
    Aead kek(@Value("${trzosik.crypto.kek:}") String base64) throws GeneralSecurityException {
        return fromBase64(base64);
    }

    static Aead fromBase64(String base64) throws GeneralSecurityException {
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(MISSING);
        }
        if (raw.length != 32) {
            throw new IllegalStateException(MISSING);
        }
        AeadConfig.register();
        AesGcmParameters params = AesGcmParameters.builder()
                .setKeySizeBytes(32)
                .setIvSizeBytes(12)
                .setTagSizeBytes(16)
                .setVariant(AesGcmParameters.Variant.NO_PREFIX)
                .build();
        AesGcmKey key = AesGcmKey.builder()
                .setParameters(params)
                .setKeyBytes(SecretBytes.copyFrom(raw, InsecureSecretKeyAccess.get()))
                .build();
        KeysetHandle handle = KeysetHandle.newBuilder()
                .addEntry(KeysetHandle.importKey(key).withRandomId().makePrimary())
                .build();
        return handle.getPrimitive(RegistryConfiguration.get(), Aead.class);
    }
}
