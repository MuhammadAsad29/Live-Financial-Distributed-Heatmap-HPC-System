package com.financialhpc.concurrent;

import com.financialhpc.model.AnalyticsResult;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public final class SyncPortfolioLedger {
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final AtomicLong processedResultCount = new AtomicLong();
    private List<AnalyticsResult> results = List.of();

    public void replace(List<AnalyticsResult> nextResults) {
        lock.writeLock().lock();
        try {
            results = List.copyOf(nextResults);
            processedResultCount.addAndGet(nextResults.size());
        } finally {
            lock.writeLock().unlock();
        }
    }

    public List<AnalyticsResult> snapshot() {
        lock.readLock().lock();
        try {
            return results;
        } finally {
            lock.readLock().unlock();
        }
    }

    public long processedResultCount() {
        return processedResultCount.get();
    }
}
