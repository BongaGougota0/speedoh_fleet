package automation.testing.speedoh.core;

import automation.testing.speedoh.config.SimulationConfig;
import automation.testing.speedoh.exceptions.ScenarioExecutionException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulationRunnerTest {

    @Test
    void emptyTaskListIsNoOp() {
        var cfg = config(1, 0, 1_000);
        var runner = new SimulationRunner(cfg);
        var runContext = runContext(cfg);

        assertDoesNotThrow(() -> runner.runTasks(List.of(), runContext));
        assertTrue(runContext.failures().isEmpty());
    }

    @Test
    void capsConcurrentTasksAtConfiguredConcurrency() {
        var cfg = config(2, 0, 10_000);
        var runner = new SimulationRunner(cfg);
        var runContext = runContext(cfg);
        var active = new AtomicInteger();
        var maxActive = new AtomicInteger();
        var completed = new AtomicInteger();
        var tasks = new ArrayList<SimulationRunner.NamedTask>();
        for (var index = 0; index < 8; index++) {
            var label = "task-" + index;
            tasks.add(new SimulationRunner.NamedTask(label, () -> {
                var current = active.incrementAndGet();
                maxActive.accumulateAndGet(current, Math::max);
                try {
                    Thread.sleep(80);
                } finally {
                    active.decrementAndGet();
                    completed.incrementAndGet();
                }
            }));
        }

        runner.runTasks(tasks, runContext);

        assertEquals(8, completed.get());
        assertTrue(maxActive.get() <= 2, "Expected at most 2 concurrent tasks but saw " + maxActive.get());
        assertTrue(runContext.failures().isEmpty());
    }

    @Test
    void staggersTaskSubmission() {
        var cfg = config(4, 80, 5_000);
        var runner = new SimulationRunner(cfg);
        var runContext = runContext(cfg);
        var starts = Collections.synchronizedList(new ArrayList<Long>());
        var tasks = new ArrayList<SimulationRunner.NamedTask>();
        for (var index = 0; index < 3; index++) {
            var label = "task-" + index;
            tasks.add(new SimulationRunner.NamedTask(label, () -> starts.add(System.nanoTime())));
        }

        runner.runTasks(tasks, runContext);

        assertEquals(3, starts.size());
        var sorted = starts.stream().sorted().toList();
        var firstGapMillis = TimeUnit.NANOSECONDS.toMillis(sorted.get(1) - sorted.get(0));
        var secondGapMillis = TimeUnit.NANOSECONDS.toMillis(sorted.get(2) - sorted.get(1));
        assertTrue(firstGapMillis >= 40, "First stagger gap was " + firstGapMillis + "ms");
        assertTrue(secondGapMillis >= 40, "Second stagger gap was " + secondGapMillis + "ms");
        assertTrue(runContext.failures().isEmpty());
    }

    @Test
    void durationTimeoutRecordsFailureAndInterruptsWorkers() {
        var cfg = config(1, 0, 200);
        var runner = new SimulationRunner(cfg);
        var runContext = runContext(cfg);
        var blocker = new CountDownLatch(1);
        var started = System.nanoTime();
        var tasks = List.of(new SimulationRunner.NamedTask("blocked", () -> {
            blocker.await(5, TimeUnit.SECONDS);
        }));

        var error = assertThrows(ScenarioExecutionException.class,
                () -> runner.runTasks(tasks, runContext));

        var elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertTrue(elapsedMillis < 3_000, "Timeout took too long: " + elapsedMillis + "ms");
        assertTrue(error.getMessage().contains("Simulation exceeded"));
        assertTrue(runContext.isCancelled());
        assertTrue(runContext.failures().stream()
                .anyMatch(failure -> failure.label().equals("runner")));
    }

    @Test
    void aggregatesMultipleTaskFailures() {
        var cfg = config(2, 0, 5_000);
        var runner = new SimulationRunner(cfg);
        var runContext = runContext(cfg);
        var tasks = List.of(
                new SimulationRunner.NamedTask("first", () -> {
                    throw new IllegalStateException("boom-one");
                }),
                new SimulationRunner.NamedTask("second", () -> {
                    throw new IllegalStateException("boom-two");
                })
        );

        var error = assertThrows(ScenarioExecutionException.class,
                () -> runner.runTasks(tasks, runContext));

        assertEquals(2, runContext.failures().size());
        assertTrue(error.getMessage().contains("first"));
        assertTrue(error.getMessage().contains("second"));
        assertTrue(error.getMessage().contains("boom-one"));
        assertTrue(error.getMessage().contains("boom-two"));
    }

    private static SimulationConfig config(int concurrency, long staggerMillis, long durationMillis) {
        var properties = new Properties();
        properties.setProperty("route.waypoints", "-26.2041,28.0473;-26.2050,28.0490");
        properties.setProperty("sim.concurrency", String.valueOf(concurrency));
        properties.setProperty("sim.staggerMillis", String.valueOf(staggerMillis));
        properties.setProperty("sim.durationMillis", String.valueOf(durationMillis));
        return new SimulationConfig(properties);
    }

    private static RunContext runContext(SimulationConfig cfg) {
        return new RunContext(cfg, new RouteSimulator(cfg.waypoints()));
    }
}
