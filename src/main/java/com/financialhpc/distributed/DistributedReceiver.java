package com.financialhpc.distributed;

import com.financialhpc.data.JsonSupport;
import com.financialhpc.data.SharedMemoryStore;
import com.financialhpc.model.Ticker;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class DistributedReceiver implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger(DistributedReceiver.class.getName());

    private final SharedMemoryStore store;
    private final String host;
    private final int port;
    private final AtomicReference<String> status = new AtomicReference<>("Connecting to Process B");
    private volatile boolean running = true;
    private volatile Socket activeSocket;
    private Thread receiverThread;

    public DistributedReceiver(SharedMemoryStore store, String host, int port) {
        this.store = store;
        this.host = host;
        this.port = port;
    }

    public void start() {
        receiverThread = new Thread(this::receiveLoop, "distributed-socket-receiver");
        receiverThread.setPriority(Thread.MAX_PRIORITY);
        receiverThread.setDaemon(true);
        receiverThread.start();
    }

    public String status() {
        return status.get();
    }

    @Override
    public void close() {
        running = false;
        Socket socket = activeSocket;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException exception) {
                LOGGER.log(Level.FINE, "Receiver socket was already closed", exception);
            }
        }
        if (receiverThread != null) {
            receiverThread.interrupt();
        }
    }

    private void receiveLoop() {
        int failures = 0;
        while (running) {
            try (Socket socket = new Socket()) {
                activeSocket = socket;
                socket.connect(new InetSocketAddress(host, port), 2_000);
                socket.setKeepAlive(true);
                status.set("Connected to Process B");
                failures = 0;
                LOGGER.info(() -> "Connected to distributed feed " + host + ":" + port);
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        socket.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while (running && (line = reader.readLine()) != null) {
                        try {
                            store.update(JsonSupport.MAPPER.readValue(line, Ticker.class));
                        } catch (IOException | IllegalArgumentException exception) {
                            LOGGER.log(Level.WARNING, "Discarded malformed distributed ticker packet", exception);
                        }
                    }
                    if (running) {
                        throw new IOException("Distributed feed closed the connection");
                    }
                }
            } catch (IOException exception) {
                activeSocket = null;
                status.set("Disconnected from Process B; retrying");
                failures++;
                if (running && (failures == 1 || failures % 10 == 0)) {
                    LOGGER.log(Level.WARNING, "Distributed feed unavailable; retry attempt " + failures, exception);
                }
                sleepBeforeRetry();
            }
        }
        activeSocket = null;
        status.set("Receiver stopped");
    }

    private void sleepBeforeRetry() {
        try {
            Thread.sleep(1_000);
        } catch (InterruptedException exception) {
            if (running) {
                Thread.currentThread().interrupt();
                LOGGER.log(Level.WARNING, "Socket receiver retry wait was interrupted", exception);
                running = false;
            }
        }
    }
}
