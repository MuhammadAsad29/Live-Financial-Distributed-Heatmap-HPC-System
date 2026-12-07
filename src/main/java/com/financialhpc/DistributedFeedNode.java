package com.financialhpc;

import com.financialhpc.concurrent.PriorityManager;
import com.financialhpc.data.CoinbaseTickerFetcher;
import com.financialhpc.distributed.BroadcastServer;
import com.financialhpc.model.Ticker;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class DistributedFeedNode {
    private static final Logger LOGGER = Logger.getLogger(DistributedFeedNode.class.getName());
    private static final int DEFAULT_PORT = 9090;

    private DistributedFeedNode() {
    }

    public static void main(String[] args) throws IOException {
        int port = args.length == 0 ? DEFAULT_PORT : Integer.parseInt(args[0]);
        BroadcastServer server = new BroadcastServer(port);
        CoinbaseTickerFetcher fetcher = new CoinbaseTickerFetcher();
        ScheduledExecutorService ingestion = Executors.newSingleThreadScheduledExecutor(
                PriorityManager.threadFactory("coinbase-ingestion-", Thread.MAX_PRIORITY, true));

        ingestion.scheduleWithFixedDelay(() -> {
            try {
                List<Ticker> tickers = fetcher.fetchAll();
                tickers.forEach(server::publish);
                LOGGER.info(() -> "Fetched and published " + tickers.size() + " Coinbase tickers");
            } catch (IOException exception) {
                LOGGER.log(Level.WARNING, "Coinbase REST polling failed; will retry", exception);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                LOGGER.log(Level.WARNING, "Coinbase polling was interrupted", exception);
            } catch (RuntimeException exception) {
                LOGGER.log(Level.SEVERE, "Unexpected Coinbase polling failure; scheduled retry remains active", exception);
            }
        }, 0, 5, TimeUnit.SECONDS);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            ingestion.shutdownNow();
            server.close();
        }, "distributed-node-shutdown"));
        server.acceptClients();
    }
}
