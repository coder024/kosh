package io.kosh.flags;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class FeatureFlagsTest {

    @Test
    void bucketsAreStableAndRoughlyUniform() {
        UUID m = UUID.randomUUID();
        assertThat(FeatureFlags.bucket("x", m)).isEqualTo(FeatureFlags.bucket("x", m));
        long inTenPercent = IntStream.range(0, 10_000)
                .filter(i -> FeatureFlags.bucket("rollout", UUID.randomUUID()) < 10).count();
        assertThat(inTenPercent).isBetween(800L, 1200L);
    }
}
