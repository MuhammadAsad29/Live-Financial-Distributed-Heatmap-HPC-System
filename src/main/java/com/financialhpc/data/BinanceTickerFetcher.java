package com.financialhpc.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.financialhpc.model.Ticker;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class BinanceTickerFetcher {
    private static final URI ENDPOINT = URI.create(
            "https://api.binance.com/api/v3/ticker/24hr?symbols="
                    + "%5B%22BTCUSDT%22%2C%22ETHUSDT%22%2C%22SOLUSDT%22%2C%22BNBUSDT%22%2C"
                    + "%22ADAUSDT%22%2C%22XRPUSDT%22%2C%22DOGEUSDT%22%2C%22AVAXUSDT%22%5D");

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public List<Ticker> fetch() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(ENDPOINT)
                .timeout(Duration.ofSeconds(8))
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Binance returned HTTP " + response.statusCode() + ": " + response.body());
        }

        JsonNode root = JsonSupport.MAPPER.readTree(response.body());
        if (!root.isArray()) {
            throw new IOException("Binance response was not a ticker array");
        }
        List<Ticker> tickers = new ArrayList<>(root.size());
        for (JsonNode node : root) {
            tickers.add(new Ticker(
                    requiredText(node, "symbol"),
                    "BINANCE",
                    requiredDouble(node, "lastPrice"),
                    requiredDouble(node, "volume"),
                    requiredDouble(node, "priceChangePercent"),
                    Instant.ofEpochMilli(node.path("closeTime").asLong())));
        }
        return List.copyOf(tickers);
    }

    private static String requiredText(JsonNode node, String field) throws IOException {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            throw new IOException("Binance ticker is missing field " + field);
        }
        return value.asText();
    }

    private static double requiredDouble(JsonNode node, String field) throws IOException {
        String text = requiredText(node, field);
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException exception) {
            throw new IOException("Binance ticker has invalid " + field + ": " + text, exception);
        }
    }
}
