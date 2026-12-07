package com.financialhpc.data;

import com.financialhpc.model.MarketSeries;
import com.financialhpc.model.Ticker;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public final class SharedMemoryStore {
    private static final int HISTORY_LIMIT = 50;

    private final ConcurrentHashMap<String, Ticker> tickers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ArrayDeque<Double>> priceHistory = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ArrayDeque<Double>> volumeHistory = new ConcurrentHashMap<>();
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final AtomicLong tickCount = new AtomicLong();

    public void update(Ticker ticker) {
        lock.writeLock().lock();
        try {
            tickers.put(ticker.key(), ticker);
            append(priceHistory, ticker.key(), ticker.price());
            append(volumeHistory, ticker.key(), ticker.volume());
            tickCount.incrementAndGet();
        } finally {
            lock.writeLock().unlock();
        }
    }

    public List<Ticker> tickersSnapshot() {
        lock.readLock().lock();
        try {
            return tickers.values().stream()
                    .sorted(Comparator.comparing(Ticker::exchange).thenComparing(Ticker::symbol))
                    .toList();
        } finally {
            lock.readLock().unlock();
        }
    }

    public Map<String, MarketSeries> seriesSnapshot() {
        lock.readLock().lock();
        try {
            Map<String, MarketSeries> result = new ConcurrentHashMap<>();
            tickers.forEach((key, ticker) -> result.put(
                    key,
                    new MarketSeries(
                            ticker,
                            toArray(priceHistory.get(key)),
                            toArray(volumeHistory.get(key)))));
            return Map.copyOf(result);
        } finally {
            lock.readLock().unlock();
        }
    }

    public long tickCount() {
        return tickCount.get();
    }

    private static void append(
            ConcurrentHashMap<String, ArrayDeque<Double>> histories,
            String key,
            double value) {
        ArrayDeque<Double> history = histories.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        history.addLast(value);
        if (history.size() > HISTORY_LIMIT) {
            history.removeFirst();
        }
    }

    private static double[] toArray(ArrayDeque<Double> history) {
        if (history == null) {
            return new double[0];
        }
        List<Double> values = new ArrayList<>(history);
        double[] result = new double[values.size()];
        for (int index = 0; index < values.size(); index++) {
            result[index] = values.get(index);
        }
        return result;
    }
}
