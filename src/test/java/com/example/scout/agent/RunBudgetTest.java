package com.example.scout.agent;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class RunBudgetTest {
    @Test
    void stopsBeforeDispatchingMoreWorkAtDeadline() {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var clock = new AtomicLong();
            var budget = new RunBudget(pool, clock::get);
            assertThat(budget.read("ACCOUNT", () -> 1).join()).isEqualTo(1);
            clock.set(Duration.ofSeconds(8).toNanos());
            assertThatThrownBy(() -> budget.read("DEPOSITS", () -> 2)).isInstanceOf(RunBudget.Exhausted.class);
            assertThatThrownBy(() -> budget.model(() -> 3)).isInstanceOf(RunBudget.Exhausted.class);
            assertThat(budget.calls()).isZero();
            assertThat(budget.reads()).containsExactly("ACCOUNT");
        }
    }

    @Test
    void limitsCallsAndRejectsRepeatedReads() {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var budget = new RunBudget(pool, System::nanoTime);
            for (int i = 0; i < 6; i++) budget.read("tool" + i, () -> 1).join();
            assertThatThrownBy(() -> budget.read("seventh", () -> 1)).isInstanceOf(RunBudget.Exhausted.class);
            for (int i = 0; i < 3; i++) assertThat(budget.model(() -> 1)).isEqualTo(1);
            assertThatThrownBy(() -> budget.model(() -> 1)).isInstanceOf(RunBudget.Exhausted.class);
            var other = new RunBudget(pool, System::nanoTime);
            other.read("ACCOUNT", () -> 1).join();
            assertThatThrownBy(() -> other.read("ACCOUNT", () -> 1)).isInstanceOf(RunBudget.Exhausted.class);
        }
    }
}
