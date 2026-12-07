package com.financialhpc.concurrent;

import com.financialhpc.model.MarketSeries;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class ArrayComputeWorker implements Callable<Map<String, Double>> {
    private static final int MOVING_AVERAGE_WINDOW = 20;

    private final AnalyticsMetric metric;
    private final Map<String, MarketSeries> series;
    private final CyclicBarrier barrier;
    private final WorkerHealthRegistry health;

    public ArrayComputeWorker(
            AnalyticsMetric metric,
            Map<String, MarketSeries> series,
            CyclicBarrier barrier,
            WorkerHealthRegistry health) {
        this.metric = metric;
        this.series = series;
        this.barrier = barrier;
        this.health = health;
    }

    @Override
    public Map<String, Double> call() throws Exception {
        Thread current = Thread.currentThread();
        health.started(current);
        try {
            Map<String, Double> result = new HashMap<>(series.size());
            for (Map.Entry<String, MarketSeries> entry : series.entrySet()) {
                result.put(entry.getKey(), compute(entry.getValue()));
            }
            barrier.await(3, TimeUnit.SECONDS);
            return Map.copyOf(result);
        } catch (BrokenBarrierException | TimeoutException exception) {
            throw new IllegalStateException("Analytics worker failed to reach the cycle barrier", exception);
        } finally {
            health.completed(current);
        }
    }

    private double compute(MarketSeries marketSeries) {
        return switch (metric) {
            case MOVING_AVERAGE -> movingAverage(marketSeries.prices());
            case VOLATILITY -> standardDeviation(marketSeries.prices());
            case VOLUME_SPIKE -> volumeSpikePercent(marketSeries.volumes());
        };
    }

    private static double movingAverage(double[] values) {
        int start = Math.max(0, values.length - MOVING_AVERAGE_WINDOW);
        return average(values, start, values.length);
    }

    private static double standardDeviation(double[] values) {
        if (values.length == 0) {
            return 0.0;
        }
        double mean = average(values, 0, values.length);
        double squaredDifferenceSum = 0.0;
        for (double value : values) {
            double difference = value - mean;
            squaredDifferenceSum += difference * difference;
        }
        return Math.sqrt(squaredDifferenceSum / values.length);
    }

    private static double volumeSpikePercent(double[] values) {
        if (values.length < 2) {
            return 0.0;
        }
        double previousAverage = average(values, 0, values.length - 1);
        if (previousAverage == 0.0) {
            return 0.0;
        }
        return ((values[values.length - 1] - previousAverage) / previousAverage) * 100.0;
    }

    private static double average(double[] values, int start, int end) {
        if (start >= end) {
            return 0.0;
        }
        double sum = 0.0;
        for (int index = start; index < end; index++) {
            sum += values[index];
        }
        return sum / (end - start);
    }
}
