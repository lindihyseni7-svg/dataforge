package online.arlindhyseni.dataforge.recipe;

import static org.assertj.core.api.Assertions.assertThat;

import online.arlindhyseni.dataforge.recipe.Recipe.Type;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ValuesTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "12|12", "-3.5|-3.5", "1,234.50|1234.50", "1.234,50|1234.50", "1,234|1234", "12,5|12.5", "0,125|0.125", "1.234.567|1234567",
        "€1,071.00|1071.00", "1.071,00 €|1071.00", "15 %|15", "1'200|1200", "2e3|2E+3", "soon|", "1.2.3|", "--1|", "1e999|", "$|",
    })
    void readsNumbers(String text, java.math.BigDecimal expected) {
        assertThat(Values.read(text, Type.NUMBER)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "2026-02-03|2026-02-03", "3/2/2026|2026-02-03", "03.02.2026|2026-02-03", "3 Feb 2026|2026-02-03", "Feb 3, 2026|2026-02-03",
        "2026-02-03T23:30:00Z|2026-02-03", "31/02/2026|", "29.02.2027|", "2026|", "2/13/2026|",
    })
    void readsDates(String text, java.time.LocalDate expected) {
        assertThat(Values.read(text, Type.DATE)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "2026-02-03T10:15:00+02:00|2026-02-03T08:15Z", "2026-02-03 10:15|2026-02-03T10:15Z", "2026-02-03T10:15:00.123Z|2026-02-03T10:15:00.123Z", "2026-02-03|", "10:15|",
    })
    void readsTimes(String text, java.time.OffsetDateTime expected) {
        assertThat(Values.read(text, Type.TIME)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"Yes|true", "po|true", "1|true", "NO|false", "false|false", "maybe|"})
    void readsYesAndNo(String text, Boolean expected) {
        assertThat(Values.read(text, Type.YES_NO)).isEqualTo(expected);
    }
}
