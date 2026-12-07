package com.financialhpc;

import com.financialhpc.concurrent.MasterAggregator;
import com.financialhpc.concurrent.PriorityManager;
import com.financialhpc.concurrent.SyncPortfolioLedger;
import com.financialhpc.data.BinanceTickerFetcher;
import com.financialhpc.data.SharedMemoryStore;
import com.financialhpc.distributed.DistributedReceiver;
import com.financialhpc.ui.HeatmapFrame;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class SharedMemoryApp {
    private static final Logger LOGGER = Logger.getLogger(SharedMemoryApp.class.getName());
    private static final int DISTRIBUTED_PORT = 9090;

    private SharedMemoryApp() {
    }

    public static void main(String[] args) {
        SharedMemoryStore store = new SharedMemoryStore();
        SyncPortfolioLedger ledger = new SyncPortfolioLedger();
        MasterAggregator aggregator = new MasterAggregator(store, ledger);
        DistributedReceiver receiver = new DistributedReceiver(store, "127.0.0.1", DISTRIBUTED_PORT);
        BinanceTickerFetcher binance = new BinanceTickerFetcher();
        ScheduledExecutorService ingestion = Executors.newSingleThreadScheduledExecutor(
                PriorityManager.threadFactory("binance-ingestion-", Thread.MAX_PRIORITY, true));
        AtomicBoolean stopped = new AtomicBoolean();
        Runnable shutdown = () -> {
            if (stopped.compareAndSet(false, true)) {
                ingestion.shutdownNow();
                receiver.close();
                aggregator.close();
            }
        };

        receiver.start();
        aggregator.start();
        ingestion.scheduleWithFixedDelay(() -> {
            try {
                var tickers = binance.fetch();
                tickers.forEach(store::update);
                LOGGER.info(() -> "Fetched " + tickers.size() + " live Binance tickers");
            } catch (IOException exception) {
                LOGGER.log(Level.WARNING, "Binance REST polling failed; will retry", exception);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                LOGGER.log(Level.WARNING, "Binance polling was interrupted", exception);
            } catch (RuntimeException exception) {
                LOGGER.log(Level.SEVERE, "Unexpected Binance polling failure; scheduled retry remains active", exception);
            }
        }, 0, 2, TimeUnit.SECONDS);

        Runtime.getRuntime().addShutdownHook(new Thread(shutdown, "shared-app-shutdown"));
        SwingUtilities.invokeLater(() -> {
            HeatmapFrame frame = new HeatmapFrame(store, ledger, aggregator, receiver, shutdown);
            frame.setVisible(true);
        });
    }
}
