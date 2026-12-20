package io.kosh.payment;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class SplitTest {

    @ParameterizedTest(name = "{0} at {1} bps -> commission {2}, seller {3}")
    @CsvSource({
            "100000, 1500, 15000, 85000",   // ₹1000 at 15%
            "999,    1500, 149,   850",     // 149.85 rounds DOWN: seller keeps the fraction
            "1,      1500, 0,     1",       // tiny payment: no commission
            "50000,  0,    0,     50000",   // commission-free
            "50000,  10000, 50000, 0"       // platform keeps everything
    })
    void splitsWithoutLosingAPaisa(long amount, int bps, long commission, long seller) {
        Split split = Split.of(amount, bps);
        assertThat(split.commission()).isEqualTo(commission);
        assertThat(split.sellerShare()).isEqualTo(seller);
        assertThat(split.commission() + split.sellerShare()).isEqualTo(amount);
    }
}
