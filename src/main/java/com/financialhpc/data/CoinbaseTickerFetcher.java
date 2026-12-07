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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class CoinbaseTickerFetcher {
    private static final Logger LOGGER = Logger.getLogger(CoinbaseTickerFetcher.class.getName());
    private static final Map<String, String> PRODUCTS = Map.of(
            "BTC-USD", "BTCUSDT",
            "ETH-USD", "ETHUSDT",
            "SOL-USD", "SOLUSDT",
            "ADA-USD", "ADAUSDT",
            "XRP-USD", "XRPUSDT",
            "DOGE-USD", "DOGEUSDT",
            "AVAX-USD", "AVAXUSDT");

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final Map<String, Double> previousPrices = new ConcurrentHashMap<>();

    public List<Ticker> fetchAll() throws IOException, InterruptedException {
        List<Ticker> result = new ArrayList<>(PRODUCTS.size());
        IOException failures = null;
        for (Map.Entry<String, String> product : new LinkedHashMap<>(PRODUCTS).entrySet()) {
            try {
                result.add(fetch(product.getKey(), product.getValue()));
            } catch (IOException exception) {
                LOGGER.log(Level.WARNING, "Could not fetch Coinbase product " + product.getKey(), exception);
                if (failures == null) {
                    failures = new IOException("One or more Coinbase products could not be fetched");
                }
                failures.addSuppressed(exception);
            }
        }
        if (result.isEmpty() && failures != null) {
            throw failures;
        }
        return List.copyOf(result);
    }

    private Ticker fetch(String productId, String symbol) throws IOException, InterruptedException {
        URI endpoint = URI.create("https://api.exchange.coinbase.com/products/" + productId + "/ticker");
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(8))
                .header("Accept", "application/json")
                .header("User-Agent", "RealtimeFinancialHpc/1.0")
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Coinbase returned HTTP " + response.statusCode()
                    + " for " + productId + ": " + response.body());
        }

        JsonNode node = JsonSupport.MAPPER.readTree(response.body());
        double price = requiredDouble(node, "price");
        double volume = requiredDouble(node, "volume");
        Double previous = previousPrices.put(productId, price);
        double change = previous == null || previous <= 0.0
                ? 0.0
                : ((price - previous) / previous) * 100.0;
        JsonNode timeNode = node.get("time");
        Instant eventTime;
        try {
            eventTime = timeNode == null || timeNode.isNull()
                    ? Instant.now()
                    : Instant.parse(timeNode.asText());
        } catch (java.time.DateTimeException exception) {
            throw new IOException("Coinbase ticker has an invalid time for " + productId, exception);
        }
        return new Ticker(symbol, "COINBASE", price, volume, change, eventTime);
    }

    private static double requiredDouble(JsonNode node, String field) throws IOException {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            throw new IOException("Coinbase ticker is missing field " + field);
        }
        try {
            return Double.parseDouble(value.asText());
        } catch (NumberFormatException exception) {
            throw new IOException("Coinbase ticker has invalid " + field + ": " + value.asText(), exception);
        }
    }
}
