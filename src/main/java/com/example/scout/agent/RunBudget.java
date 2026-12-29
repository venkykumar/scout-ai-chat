package com.example.scout.agent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** The orchestrator reserves each call before dispatch. Workers never change the counters. */
final class RunBudget {
    private final ExecutorService executor;
    private final LongSupplier clock;
    private final long started;
    private final List<String> reads = new ArrayList<>();
    private int calls;
    private static final long LIMIT = Duration.ofSeconds(8).toNanos();
    private static final long READ_LIMIT = Duration.ofSeconds(2).toNanos();

    RunBudget(ExecutorService executor, LongSupplier clock) {
        this.executor = executor;
        this.clock = clock;
        this.started = clock.getAsLong();
    }

    long elapsed() { return clock.getAsLong() - started; }
    int calls() { return calls; }
    List<String> reads() { return List.copyOf(reads); }

    private long remaining() {
        long time = LIMIT - elapsed();
        if (time <= 0) throw new Exhausted();
        return time;
    }

    <T> CompletableFuture<T> read(String name, Supplier<T> action) {
        long timeout = Math.min(remaining(), READ_LIMIT);
        if (reads.size() >= 6 || reads.contains(name)) throw new Exhausted();
        reads.add(name);
        return CompletableFuture.supplyAsync(action, executor).orTimeout(timeout, TimeUnit.NANOSECONDS);
    }

    <T> T model(Supplier<T> action) {
        long timeout = remaining();
        if (calls >= 3) throw new Exhausted();
        calls++;
        Future<T> pending = executor.submit(action::get);
        try {
            return pending.get(timeout, TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            pending.cancel(true);
            throw new Exhausted();
        } catch (InterruptedException e) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new Exhausted();
        } catch (ExecutionException e) {
            return null; // Reject an unavailable plan or use the supported answer template.
        }
    }

    static final class Exhausted extends RuntimeException {}
}
