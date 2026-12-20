package io.kosh.common;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class MoneyTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "0|INR|₹0.00", "85000|INR|₹850.00", "4250000|INR|₹42,500.00", "12345678|INR|₹1,23,456.78",
            "1000000000|INR|₹1,00,00,000.00", "199999|USD|$1,999.99", "-5000|INR|-₹50.00"})
    void displaysWithIndianGrouping(long minor, String ccy, String expected) {
        assertThat(Money.display(minor, ccy)).isEqualTo(expected);
    }
}
