package com.financialhpc.concurrent;

import java.util.Collection;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Logger;

public final class WatchdogDaemon implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger(WatchdogDaemon.class.getName());
    private static final long STALL_LIMIT_NANOS = TimeUnit.SECONDS.toNanos(3);

    private final ThreadPoolExecutor workers;
    private final Collection<Thread> workerThreads;
    private final WorkerHealthRegistry health;
    private final Consumer<String> statusListener;
    private final ScheduledExecutorService scheduler = java.util.concurrent.Executors
            .newSingleThreadScheduledExecutor(
                    PriorityManager.threadFactory("watchdog-", Thread.MIN_PRIORITY, true));
    private final Set<Thread> reportedDead = ConcurrentHashMap.newKeySet();
    private final Set<Thread> reportedStalled = ConcurrentHashMap.newKeySet();
    private ScheduledFuture<?> monitorTask;

    public WatchdogDaemon(
            ThreadPoolExecutor workers,
            Collection<Thread> workerThreads,
            WorkerHealthRegistry health,
            Consumer<String> statusListener) {
        this.workers = workers;
        this.workerThreads = workerThreads;
        this.health = health;
        this.statusListener = statusListener;
    }

    public void start() {
        monitorTask = scheduler.scheduleAtFixedRate(this::checkWorkers, 1, 1, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        if (monitorTask != null) {
            monitorTask.cancel(true);
        }
        scheduler.shutdownNow();
    }

    private void checkWorkers() {
        for (Thread thread : workerThreads) {
            if (!thread.isAlive() && !workers.isShutdown() && reportedDead.add(thread)) {
                String message = thread.getName() + " stopped; replenishing the worker pool";
                LOGGER.warning(message);
                statusListener.accept(message);
                workers.prestartAllCoreThreads();
            }
        }

        long now = System.nanoTime();
        Set<Thread> currentlyStalled = ConcurrentHashMap.newKeySet();
        health.activeWorkers().forEach((thread, startedAt) -> {
            if (now - startedAt > STALL_LIMIT_NANOS) {
                currentlyStalled.add(thread);
                if (reportedStalled.add(thread)) {
                    String message = thread.getName() + " exceeded the 3-second analytics deadline";
                    LOGGER.warning(message);
                    statusListener.accept(message);
                }
            }
        });
        reportedStalled.retainAll(currentlyStalled);
    }
}
