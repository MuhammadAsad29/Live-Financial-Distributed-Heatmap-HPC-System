package com.financialhpc.model;

public record MarketSeries(Ticker ticker, double[] prices, double[] volumes) {
    public MarketSeries {
        prices = prices.clone();
        volumes = volumes.clone();
    }

    @Override
    public double[] prices() {
        return prices.clone();
    }

    @Override
    public double[] volumes() {
        return volumes.clone();
    }
}
