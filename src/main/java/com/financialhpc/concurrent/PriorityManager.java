package com.financialhpc.concurrent;

import java.util.Objects;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

public final class PriorityManager {
    private PriorityManager() {
    }

    public static ThreadFactory threadFactory(String namePrefix, int priority, boolean daemon) {
        Objects.requireNonNull(namePrefix, "namePrefix");
        if (priority < Thread.MIN_PRIORITY || priority > Thread.MAX_PRIORITY) {
            throw new IllegalArgumentException("priority is outside the supported range");
        }
        AtomicInteger sequence = new AtomicInteger();
        return task -> {
            Thread thread = new Thread(task, namePrefix + sequence.incrementAndGet());
            thread.setPriority(priority);
            thread.setDaemon(daemon);
            return thread;
        };
    }
}
