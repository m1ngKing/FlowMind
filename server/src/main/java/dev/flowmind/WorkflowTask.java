package dev.flowmind;

import java.util.*;

/** One HTTP request owns coordination. Python receives a different UUID for each model call. */
final class WorkflowTask {
    final Actor actor = Actor.current();
    private final Set<UUID> calls = new HashSet<>();
    private Thread owner;
    private volatile boolean stopped;

    synchronized void begin() {
        owner = Thread.currentThread();
    }

    synchronized UUID registerCall() {
        if (stopped) throw new IllegalArgumentException("已停止");
        UUID id = UUID.randomUUID();
        calls.add(id);
        return id;
    }

    synchronized void unregister(UUID id) {
        calls.remove(id);
    }

    synchronized List<UUID> stop() {
        stopped = true;
        if (owner != null) owner.interrupt();
        return List.copyOf(calls);
    }

    boolean stopped() {
        return stopped || Thread.currentThread().isInterrupted();
    }

    synchronized boolean finish() {
        owner = null;
        Thread.interrupted();
        return stopped;
    }
}
