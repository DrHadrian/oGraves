package de.drhadrian.oGraves;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Where {@link Threads} runs tasks for blocks and entities (MockBukkit: every region is the main thread). */
class ThreadsTest {

    private ServerMock server;
    private Threads threads;
    private World world;

    @BeforeEach
    void setUp() {
        this.server = MockBukkit.mock();
        final Plugin plugin = MockBukkit.createMockPlugin("ThreadsTest");
        this.threads = new Threads(plugin);
        this.world = this.server.addSimpleWorld("world");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void aBlockTaskRunsAtOnceOnTheThreadThatOwnsTheBlock() {
        final AtomicInteger runs = new AtomicInteger();
        this.threads.atLocation(new Location(this.world, 10, 64, 10), runs::incrementAndGet);
        assertEquals(1, runs.get());
    }

    @Test
    void aBlockTaskFromAnotherThreadWaitsForThatRegionsTick() throws Exception {
        final AtomicInteger runs = new AtomicInteger();
        CompletableFuture.runAsync(() -> this.threads.atLocation(new Location(this.world, 10, 64, 10), runs::incrementAndGet))
            .get(5, TimeUnit.SECONDS);
        assertEquals(0, runs.get(), "not run on the wrong thread");
        this.server.getScheduler().performOneTick();
        assertEquals(1, runs.get());
    }

    @Test
    void anEntityTaskRunsAtOnceOnTheThreadThatOwnsTheEntity() {
        final Entity entity = this.server.addPlayer();
        final AtomicInteger runs = new AtomicInteger();
        this.threads.onEntity(entity, runs::incrementAndGet, null);
        assertEquals(1, runs.get());
    }
}
