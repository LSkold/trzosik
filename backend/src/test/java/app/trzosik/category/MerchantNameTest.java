package app.trzosik.category;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MerchantNameTest {

    static String key(String counterparty, String description) {
        return MerchantName.of(counterparty, description).key();
    }

    @Test
    void dropsStoreNumbersCitiesCountryAndDates() {
        assertThat(key("", "ŻABKA Z1234 K.1 WARSZAWA POL 2026-11-03")).isEqualTo("ZABKA");
        assertThat(key(null, "ZABKA Z5678 KRAKOW POL 2026-10-01")).isEqualTo("ZABKA");
    }

    @Test
    void keepsPolishLettersForTheScreenOnly() {
        MerchantName name = MerchantName.of("", "SKLEP ŻÓŁTY ŚLĄSK SP. Z O.O.  TESTOWO POL 2026-10-29");
        assertThat(name.key()).isEqualTo("SKLEP ZOLTY SLASK TESTOWO");
        assertThat(name.display()).isEqualTo("Sklep Żółty Śląsk Testowo");
    }

    @Test
    void removesLegalFormsAnywhere() {
        assertThat(key("FIRMA TESTOWA SA", "WYNAGRODZENIE")).isEqualTo("FIRMA TESTOWA");
        assertThat(key("FIRMA TESTOWA SPÓŁKA Z OGRANICZONĄ ODPOWIEDZIALNOŚCIĄ", "")).isEqualTo("FIRMA TESTOWA");
        assertThat(key("FIRMA TESTOWA SP. Z O.O. SP.K.", "")).isEqualTo("FIRMA TESTOWA");
        assertThat(key("TESTOWA S.A.", "")).isEqualTo("TESTOWA");
    }

    @Test
    void prefersTheCounterpartyOverTheDescription() {
        assertThat(key("JAN TESTOWY", "NA ZYCIE")).isEqualTo("JAN TESTOWY");
    }

    @Test
    void looksBehindPaymentProcessors() {
        assertThat(key("PAYU S.A.", "ALLEGRO.PL ZAMOWIENIE 123")).isEqualTo("ALLEGRO ZAMOWIENIE");
        assertThat(key("PRZELEWY24", "SKLEP TESTOWY")).isEqualTo("SKLEP TESTOWY");
        assertThat(key("PAYU S.A. UL. GRUNWALDZKA 182 60-166 POZNAN", "SKLEP TESTOWY")).isEqualTo("SKLEP TESTOWY");
        assertThat(key("PayPal Europe S.a.r.l. et Cie S.C.A", "SKLEP TESTOWY")).isEqualTo("SKLEP TESTOWY");
        assertThat(key("PAYU S.A.", "")).as("nothing behind it: the processor itself").isEqualTo("PAYU");
    }

    @Test
    void keepsTheFirstWordEvenWhenItIsACity() {
        assertThat(key("", "WARSZAWA SPORT CENTRUM")).isEqualTo("WARSZAWA SPORT CENTRUM");
    }

    @Test
    void capsTheNameAtFourWords() {
        assertThat(key("", "JEDEN DWA TRZY CZTERY PIEC")).isEqualTo("JEDEN DWA TRZY CZTERY");
    }

    @Test
    void namesAnEmptyRowBezNazwy() {
        assertThat(MerchantName.of("", "  ")).isEqualTo(MerchantName.UNKNOWN);
        assertThat(MerchantName.of(null, "123 456")).isEqualTo(MerchantName.UNKNOWN);
    }

    @Test
    void neverPrintsTheName() {
        assertThat(MerchantName.of("JAN TESTOWY", "").toString()).doesNotContain("JAN");
    }
}
