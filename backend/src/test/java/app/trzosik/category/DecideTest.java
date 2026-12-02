package app.trzosik.category;

import static org.assertj.core.api.Assertions.assertThat;

import app.trzosik.category.Categorizer.Assignment;
import app.trzosik.category.Categorizer.Merchant;
import app.trzosik.category.Categorizer.Source;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The priority rules of {@link Categorizer#decide}, without a database. */
class DecideTest {

    static final Merchant NEW = new Merchant(1L, null);
    static final Merchant CHOSEN_FUN = new Merchant(1L, CategoryCode.FUN.id);
    static final Optional<CategoryCode> ORLEN = Optional.of(CategoryCode.TRANSPORT);

    static String decide(Merchant m, Optional<CategoryCode> dictionary, long amount, long biggestPayment) {
        Assignment a = Categorizer.decide(m, dictionary, amount, biggestPayment);
        return CategoryCode.values()[(int) a.categoryId() - 1] + "/" + a.source();
    }

    @Test
    void paymentsFollowChoiceThenDictionaryThenBezKategorii() {
        assertThat(decide(CHOSEN_FUN, ORLEN, -5000, 5000)).isEqualTo("FUN/USER");
        assertThat(decide(NEW, ORLEN, -5000, 5000)).isEqualTo("TRANSPORT/DICTIONARY");
        assertThat(decide(NEW, Optional.empty(), -5000, 5000)).isEqualTo("UNCATEGORIZED/NONE");
    }

    @Test
    void aSalaryFromACompanyInTheDictionaryIsIncome() {
        // PKN ORLEN as an employer: +5 000 zł, never paid that much at its stations.
        assertThat(decide(NEW, ORLEN, 500000, 30000)).isEqualTo("INCOME/DIRECTION");
        assertThat(decide(NEW, ORLEN, 500000, 0)).isEqualTo("INCOME/DIRECTION");
    }

    @Test
    void moneyBackUpToTheBiggestPaymentIsARefund() {
        assertThat(decide(NEW, ORLEN, 30000, 30000)).isEqualTo("TRANSPORT/DICTIONARY");
        assertThat(decide(CHOSEN_FUN, Optional.empty(), 1000, 5000)).isEqualTo("FUN/USER");
        assertThat(decide(CHOSEN_FUN, Optional.empty(), 6000, 5000)).isEqualTo("INCOME/DIRECTION");
    }

    @Test
    void moneyInWithNoCategoryIsIncome() {
        assertThat(decide(NEW, Optional.empty(), 100, 1000)).isEqualTo("INCOME/DIRECTION");
    }

    @Test
    void namelessRowsKeepNoTexts() {
        Assignment a = Categorizer.decide(new Merchant(null, null), Optional.empty(), -100, 0);
        assertThat(a.source()).isEqualTo(Source.NONE);
        assertThat(a.keepTexts()).isFalse();
        assertThat(Categorizer.decide(NEW, Optional.empty(), -100, 0).keepTexts()).isTrue();
    }
}
