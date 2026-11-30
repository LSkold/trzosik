package app.trzosik.shared.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.crypto.tink.Aead;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class KeyEncryptionKeyTest {

    static final String FAKE_KEK = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=";

    @Test
    void refusesToStartWithoutAProperKey() {
        assertThatThrownBy(() -> KeyEncryptionKey.fromBase64("")).hasMessageContaining("TRZOSIK_KEK");
        assertThatThrownBy(() -> KeyEncryptionKey.fromBase64("not base64!")).hasMessageContaining("TRZOSIK_KEK");
        assertThatThrownBy(() -> KeyEncryptionKey.fromBase64("AQID")).hasMessageContaining("TRZOSIK_KEK");
    }

    @Test
    void roundTripsWithTheSameKey() throws Exception {
        Aead a = KeyEncryptionKey.fromBase64(FAKE_KEK);
        Aead b = KeyEncryptionKey.fromBase64(FAKE_KEK);
        byte[] ad = "ctx".getBytes(StandardCharsets.UTF_8);
        byte[] ct = a.encrypt("secret".getBytes(StandardCharsets.UTF_8), ad);
        assertThat(new String(b.decrypt(ct, ad), StandardCharsets.UTF_8)).isEqualTo("secret");
    }
}
