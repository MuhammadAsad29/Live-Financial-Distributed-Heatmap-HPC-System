package com.financialhpc.model;

import java.time.Instant;
import java.util.Objects;

public record Ticker(
        String symbol,
        String exchange,
        double price,
        double volume,
        double changePercent,
        Instant eventTime) {

    public Ticker {
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(exchange, "exchange");
        Objects.requireNonNull(eventTime, "eventTime");
        if (symbol.isBlank() || exchange.isBlank()) {
            throw new IllegalArgumentException("symbol and exchange must not be blank");
        }
        if (!Double.isFinite(price) || price <= 0.0) {
            throw new IllegalArgumentException("price must be a finite positive number");
        }
        if (!Double.isFinite(volume) || volume < 0.0 || !Double.isFinite(changePercent)) {
            throw new IllegalArgumentException("volume and changePercent must be finite");
        }
    }

    public String key() {
        return exchange + ":" + symbol;
    }
}
