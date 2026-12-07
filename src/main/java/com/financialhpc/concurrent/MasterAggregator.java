package com.financialhpc.concurrent;

import com.financialhpc.data.SharedMemoryStore;
import com.financialhpc.model.AnalyticsResult;
import com.financialhpc.model.MarketSeries;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class MasterAggregator implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger(MasterAggregator.class.getName());
    private static final int WORKER_COUNT = 3;
    private static final Path EXPORT_PATH = Path.of("target", "live-prices.csv");

    private final SharedMemoryStore store;
    private final SyncPortfolioLedger ledger;
    private final WorkerHealthRegistry health = new WorkerHealthRegistry();
    private final Collection<Thread> workerThreads = new CopyOnWriteArrayList<>();
    private final ThreadPoolExecutor workers;
    private final ScheduledExecutorService master = Executors.newSingleThreadScheduledExecutor(
            PriorityManager.threadFactory("master-aggregator-", Thread.NORM_PRIORITY, true));
    private final AtomicReference<String> status = new AtomicReference<>("Analytics initializing");
    private final WatchdogDaemon watchdog;

    public MasterAggregator(SharedMemoryStore store, SyncPortfolioLedger ledger) {
        this.store = store;
        this.ledger = ledger;
        ThreadFactory priorityFactory = PriorityManager.threadFactory(
                "analytics-worker-", Thread.NORM_PRIORITY, true);
        ThreadFactory trackingFactory = task -> {
            Thread thread = priorityFactory.newThread(task);
            workerThreads.add(thread);
            return thread;
        };
        workers = new ThreadPoolExecutor(
                WORKER_COUNT,
                WORKER_COUNT,
                0,
                TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(),
                trackingFactory);
        watchdog = new WatchdogDaemon(workers, workerThreads, health, this::setStatus);
    }

    public void start() {
        workers.prestartAllCoreThreads();
        watchdog.start();
        master.scheduleWithFixedDelay(this::runAnalyticsCycle, 0, 2, TimeUnit.SECONDS);
    }

    public List<Thread> workerThreads() {
        return List.copyOf(workerThreads);
    }

    public int activeWorkerCount() {
        return workers.getActiveCount();
    }

    public String status() {
        return status.get();
    }

    @Override
    public void close() {
        watchdog.close();
        master.shutdownNow();
        workers.shutdownNow();
    }

    private void runAnalyticsCycle() {
        Map<String, MarketSeries> snapshot = store.seriesSnapshot();
        if (snapshot.isEmpty()) {
            setStatus("Waiting for live ticker data");
            return;
        }

        CyclicBarrier barrier = new CyclicBarrier(WORKER_COUNT);
        List<Future<Map<String, Double>>> futures;
        try {
            futures = workers.invokeAll(List.of(
                    new ArrayComputeWorker(AnalyticsMetric.MOVING_AVERAGE, snapshot, barrier, health),
                    new ArrayComputeWorker(AnalyticsMetric.VOLATILITY, snapshot, barrier, health),
                    new ArrayComputeWorker(AnalyticsMetric.VOLUME_SPIKE, snapshot, barrier, health)),
                    3,
                    TimeUnit.SECONDS);

            Map<AnalyticsMetric, Map<String, Double>> computed = new EnumMap<>(AnalyticsMetric.class);
            AnalyticsMetric[] metrics = AnalyticsMetric.values();
            for (int index = 0; index < futures.size(); index++) {
                Future<Map<String, Double>> future = futures.get(index);
                if (future.isCancelled()) {
                    throw new TimeoutException("One or more array workers exceeded 3 seconds");
                }
                computed.put(metrics[index], future.get());
            }

            List<AnalyticsResult> aggregated = new ArrayList<>(snapshot.size());
            for (Map.Entry<String, MarketSeries> entry : snapshot.entrySet()) {
                String key = entry.getKey();
                aggregated.add(new AnalyticsResult(
                        entry.getValue().ticker(),
                        computed.get(AnalyticsMetric.MOVING_AVERAGE).get(key),
                        computed.get(AnalyticsMetric.VOLATILITY).get(key),
                        computed.get(AnalyticsMetric.VOLUME_SPIKE).get(key)));
            }
            ledger.replace(aggregated);
            exportForOpenMp(aggregated);
            setStatus("Analytics healthy; synchronized " + aggregated.size() + " tickers");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            LOGGER.log(Level.WARNING, "Master analytics cycle was interrupted", exception);
            setStatus("Analytics interrupted");
        } catch (ExecutionException | TimeoutException exception) {
            LOGGER.log(Level.WARNING, "Master could not complete analytics cycle; next cycle will retry", exception);
            setStatus("Analytics worker delayed; retrying next cycle");
        } catch (IOException exception) {
            LOGGER.log(Level.WARNING, "Could not export current tickers for OpenMP", exception);
            setStatus("Analytics healthy; CSV export failed: " + exception.getMessage());
        }
    }

    private static void exportForOpenMp(List<AnalyticsResult> results) throws IOException {
        Files.createDirectories(EXPORT_PATH.getParent());
        Path temporaryPath = EXPORT_PATH.resolveSibling(EXPORT_PATH.getFileName() + ".tmp");
        StringBuilder csv = new StringBuilder(
                "symbol,price,volume,changePercent,movingAverage,volatility,volumeSpikePercent\n");
        for (AnalyticsResult result : results) {
            csv.append(result.ticker().symbol()).append(',')
                    .append(result.ticker().price()).append(',')
                    .append(result.ticker().volume()).append(',')
                    .append(result.ticker().changePercent()).append(',')
                    .append(result.movingAverage()).append(',')
                    .append(result.volatility()).append(',')
                    .append(result.volumeSpikePercent()).append('\n');
        }
        Files.writeString(
                temporaryPath,
                csv,
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
        try {
            Files.move(
                    temporaryPath,
                    EXPORT_PATH,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(
                    temporaryPath,
                    EXPORT_PATH,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void setStatus(String message) {
        status.set(message);
    }
}
