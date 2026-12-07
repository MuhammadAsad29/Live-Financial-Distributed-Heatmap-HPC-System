package com.financialhpc.concurrent;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class WorkerHealthRegistry {
    private final Map<Thread, Long> activeSince = new ConcurrentHashMap<>();

    public void started(Thread thread) {
        activeSince.put(thread, System.nanoTime());
    }

    public void completed(Thread thread) {
        activeSince.remove(thread);
    }

    public Map<Thread, Long> activeWorkers() {
        return Map.copyOf(activeSince);
    }
}
