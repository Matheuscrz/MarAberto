package com.maraberto.analytics.domain;

/** Granularidade temporal para séries analíticas. */
public enum TimeGranularity {
    HOUR("hour"),
    DAY("day"),
    WEEK("week");

    private final String pgTruncUnit;

    TimeGranularity(String pgTruncUnit) {
        this.pgTruncUnit = pgTruncUnit;
    }

    public String pgTruncUnit() {
        return pgTruncUnit;
    }
}
