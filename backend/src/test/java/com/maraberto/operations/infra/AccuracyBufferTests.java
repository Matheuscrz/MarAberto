package com.maraberto.operations.infra;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AccuracyBufferTests {

    @Test
    void normalizesInvalidAndNullAccuracyToZero() {
        assertThat(JdbcEligibleRespondersRepository.normalizeAccuracyBuffer(null)).isZero();
        assertThat(JdbcEligibleRespondersRepository.normalizeAccuracyBuffer(-5.0)).isZero();
        assertThat(JdbcEligibleRespondersRepository.normalizeAccuracyBuffer(Double.NaN)).isZero();
        assertThat(JdbcEligibleRespondersRepository.normalizeAccuracyBuffer(Double.POSITIVE_INFINITY)).isZero();
    }

    @Test
    void keepsReasonableAccuracyAndCapsExtremeUncertainty() {
        assertThat(JdbcEligibleRespondersRepository.normalizeAccuracyBuffer(120.0)).isEqualTo(120.0);
        assertThat(JdbcEligibleRespondersRepository.normalizeAccuracyBuffer(5000.0)).isEqualTo(1500.0);
    }
}
