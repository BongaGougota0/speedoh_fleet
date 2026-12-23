package automation.testing.speedoh.core;

import automation.testing.speedoh.config.SimulationConfig;
import automation.testing.speedoh.exceptions.ScenarioExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class SimulationRunner {

    private static final Logger log = LoggerFactory.getLogger(SimulationRunner.class);

    private final SimulationConfig cfg;

    public SimulationRunner(SimulationConfig cfg) {
        this.cfg = cfg;
    }

    public void runAll(List<SimulatedUser> users, RunContext runContext) {
        var tasks = users.stream()
                .map(user -> new NamedTask(user.user().email(), () -> {
                    user.call();
                }))
                .toList();
        runTasks(tasks, runContext);
    }

    public void runTasks(List<NamedTask> tasks, RunContext runContext) {
        if (tasks.isEmpty()) {
            return;
        }
        var threads = Math.max(1, Math.min(tasks.size(), Math.max(1, cfg.concurrency())));
        var staggerMillis = Math.max(0L, cfg.asLong("sim.staggerMillis", 0L));
        var durationMillis = cfg.asLong("sim.durationMillis", 300_000L);
        var pool = Executors.newFixedThreadPool(threads, namedDaemonFactory("sim-user"));
        var scheduler = Executors.newSingleThreadScheduledExecutor(namedDaemonFactory("sim-stagger"));
        var completed = new CountDownLatch(tasks.size());
        for (var index = 0; index < tasks.size(); index++) {
            var task = tasks.get(index);
            long delay = index * staggerMillis;
            scheduler.schedule(() -> pool.submit(() -> {
                if (runContext.isCancelled()) {
                    completed.countDown();
                    return;
                }
                try {
                    task.task().run();
                } catch (Throwable ex) {
                    log.error("Simulated task {} failed: {}", task.label(), ex.getMessage(), ex);
                    runContext.recordFailure(task.label(), ex);
                } finally {
                    completed.countDown();
                }
            }), delay, TimeUnit.MILLISECONDS);
        }
        scheduler.shutdown();
        boolean finished;
        try {
            finished = completed.await(durationMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            runContext.recordFailure("runner", ex);
            finished = false;
        } finally {
            scheduler.shutdownNow();
            pool.shutdownNow();
            try {
                pool.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
        if (!finished) {
            runContext.recordFailure("runner",
                    new ScenarioExecutionException("Simulation exceeded sim.durationMillis=" + durationMillis));
        }
        var failures = runContext.failures();
        if (!failures.isEmpty()) {
            throw new ScenarioExecutionException(runContext.failureSummary(), failures.get(0).error());
        }
    }

    private static ThreadFactory namedDaemonFactory(String prefix) {
        var counter = new AtomicInteger();
        return runnable -> {
            var thread = new Thread(runnable, prefix + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    public record NamedTask(String label,
                            Task task) {
    }

    @FunctionalInterface
    public interface Task {
        void run() throws Exception;
    }
}
