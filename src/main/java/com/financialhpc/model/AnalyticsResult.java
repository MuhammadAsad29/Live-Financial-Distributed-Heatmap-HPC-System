package com.financialhpc.model;

public record AnalyticsResult(
        Ticker ticker,
        double movingAverage,
        double volatility,
        double volumeSpikePercent) {
}
