package io.github.sagzv799.timesheet.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CsvWriterTest {

    @Test
    void plainFieldsAreLeftAloneAndRowsEndWithCrlf() {
        assertThat(new CsvWriter().row(List.of("ACME", "Website", new BigDecimal("1.50"))).toString())
                .isEqualTo("ACME,Website,1.50\r\n");
    }

    @Test
    void commasQuotesAndLineBreaksAreQuoted() {
        assertThat(CsvWriter.field("Acme, Inc.")).isEqualTo("\"Acme, Inc.\"");
        assertThat(CsvWriter.field("the \"big\" one")).isEqualTo("\"the \"\"big\"\" one\"");
        assertThat(CsvWriter.field("two\nlines")).isEqualTo("\"two\nlines\"");
    }

    @ParameterizedTest(name = "{0} arrives as text")
    @ValueSource(strings = {"=1+1", "+1+1", "-2+3", "@SUM(A1:A9)"})
    void textThatSpreadsheetsWouldRunAsAFormulaIsDefused(String input) {
        assertThat(CsvWriter.field(input)).isEqualTo("'" + input);
    }

    @Test
    void aFormulaWithCommasIsDefusedAndQuoted() {
        assertThat(CsvWriter.field("=HYPERLINK(\"http://evil\",\"click\")"))
                .isEqualTo("\"'=HYPERLINK(\"\"http://evil\"\",\"\"click\"\")\"");
    }

    @Test
    void tabsAndCarriageReturnsAtTheStartAreDefusedToo() {
        assertThat(CsvWriter.field("\t=1")).startsWith("'\t");
        assertThat(CsvWriter.field("\r=1")).startsWith("\"'\r");
    }

    @Test
    void numbersStayNumbersEvenIfNegative() {
        assertThat(CsvWriter.field(new BigDecimal("-1.25"))).isEqualTo("-1.25");
    }

    @Test
    void nullIsAnEmptyField() {
        assertThat(new CsvWriter().row(Arrays.asList("a", null, "c")).toString()).isEqualTo("a,,c\r\n");
    }
}
