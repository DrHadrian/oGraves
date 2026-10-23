package de.drhadrian.oGraves.health;

import de.drhadrian.oGraves.support.RecordingLogger;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HealthCheckRunnerTest {

    private final RecordingLogger logs = new RecordingLogger();
    private final List<Runnable> asyncTasks = new ArrayList<>();
    private final Executor async = this.asyncTasks::add;
    private final AtomicLong clock = new AtomicLong();

    private HealthCheckRunner runner() {
        return new HealthCheckRunner("ograves", this.logs.logger(), this.async, this.clock::get);
    }

    private static HealthCheck check(final String id, final boolean fast, final boolean blocking, final ResultSupplier result) {
        return new HealthCheck() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public boolean fast() {
                return fast;
            }

            @Override
            public boolean blocking() {
                return blocking;
            }

            @Override
            public Result run() throws Exception {
                return result.get();
            }
        };
    }

    private interface ResultSupplier {
        HealthCheck.Result get() throws Exception;
    }

    @Test
    void fastRunSkipsSlowChecksAndKeepsTheOrder() {
        final HealthCheckRunner runner = this.runner();
        runner.register(check("a", true, false, () -> HealthCheck.Result.ok(Component.text("1"))));
        runner.register(check("slow", false, false, () -> HealthCheck.Result.ok(Component.text("2"))));
        runner.register(check("b", true, false, () -> HealthCheck.Result.warn(Component.text("3"), Component.text("why"))));

        final HealthReport fast = runner.run(false).join();
        assertEquals(List.of("a", "b"), fast.entries().stream().map(HealthReport.Entry::id).toList());
        assertEquals(1, fast.count(HealthCheck.State.OK));
        assertEquals(1, fast.count(HealthCheck.State.WARN));
        assertEquals(List.of("b"), fast.problems().stream().map(HealthReport.Entry::id).toList());

        assertEquals(List.of("a", "slow", "b"), runner.run(true).join().entries().stream().map(HealthReport.Entry::id).toList());
    }

    @Test
    void blockingChecksRunOnTheAsyncExecutor() {
        final HealthCheckRunner runner = this.runner();
        runner.register(check("db", true, true, () -> HealthCheck.Result.ok(Component.text("SQLite"))));
        final var future = runner.run(false);
        assertEquals(1, this.asyncTasks.size(), "handed to the executor");
        assertTrue(!future.isDone(), "waits for the async check");
        this.asyncTasks.getFirst().run();
        assertEquals(HealthCheck.State.OK, future.join().entries().getFirst().result().state());
    }

    @Test
    void exceptionsAndMissingResultsCountAsFailures() {
        final HealthCheckRunner runner = this.runner();
        runner.register(check("boom", true, false, () -> {
            throw new IllegalStateException("database closed");
        }));
        runner.register(check("nothing", true, false, () -> null));
        runner.register(check("async-boom", true, true, () -> {
            throw new java.io.IOException("disk");
        }));
        runner.register(check("silent", true, false, () -> {
            throw new IllegalStateException();
        }));
        final var future = runner.run(false);
        this.asyncTasks.forEach(Runnable::run);
        final HealthReport report = future.join();

        assertEquals(4, report.count(HealthCheck.State.FAIL));
        final HealthCheck.Result boom = report.entries().getFirst().result();
        assertEquals(Component.text("IllegalStateException"), boom.value());
        assertEquals(Component.text("database closed"), boom.reason());
        assertEquals(Component.translatable("ograves.status.see-log"), report.entries().getLast().result().reason(),
            "without a message the reason points to the log");
        assertEquals(4, this.logs.entries().stream().filter(r -> r.level() == RecordingLogger.Level.ERROR && r.error() != null).count(),
            "each failure is logged with its stack trace");
    }

    @Test
    void resultFactories() {
        assertNull(HealthCheck.Result.ok(Component.text("x")).reason());
        assertNotNull(HealthCheck.Result.fail(Component.text("x"), Component.text("y")).reason());
    }

    @Test
    void consoleSummary() {
        final HealthCheckRunner runner = this.runner();
        runner.register(check("version", true, false, () -> {
            this.clock.addAndGet(38_000_000);
            return HealthCheck.Result.ok(Component.text("1.0.0"));
        }));
        runner.register(check("config", true, false, () -> HealthCheck.Result.warn(Component.text("1 invalid value"), Component.text("max-price"))));
        runner.log("Startup checks", runner.run(false).join());

        assertEquals("Startup checks: 1 OK, 1 warning, 0 failed (38 ms)", this.logs.entries().get(0).message());
        assertEquals(RecordingLogger.Level.WARN, this.logs.entries().get(0).level());
        assertTrue(this.logs.entries().get(1).message().startsWith("  WARN "), this.logs.entries().get(1).message());
        assertTrue(this.logs.entries().get(1).message().endsWith(": 1 invalid value - max-price"), this.logs.entries().get(1).message());

        this.logs.clear();
        final HealthCheckRunner healthy = this.runner();
        healthy.register(check("version", true, false, () -> HealthCheck.Result.ok(Component.text("1.0.0"))));
        healthy.log("Startup checks", healthy.run(false).join());
        assertEquals(1, this.logs.entries().size());
        assertEquals(RecordingLogger.Level.INFO, this.logs.entries().getFirst().level());
    }
}
