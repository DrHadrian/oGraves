package de.drhadrian.oGraves.support;

import de.drhadrian.oGraves.Main;
import de.drhadrian.oGraves.grave.GraveService;
import de.drhadrian.oGraves.storage.StorageManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.lang.reflect.Field;

/**
 * Starts a simulated Paper server with oGraves loaded, and shuts it down after each test.
 */
public abstract class PluginTestBase {

    protected ServerMock server;
    protected TestMain plugin;
    protected WorldMock world;

    @BeforeEach
    void startServer() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("world");
        this.plugin = MockBukkit.load(TestMain.class);
    }

    @AfterEach
    void stopServer() {
        MockBukkit.unmock();
    }

    /**
     * Reloads and waits until graves from a newly opened storage are in: they are read on the storage
     * thread (writes wait meanwhile) and swapped in on the next tick of the global thread.
     */
    protected void reloadAndWait() {
        this.plugin.reload();
        awaitGravesLoaded(this.server, this.service().storage());
    }

    public static void awaitGravesLoaded(final ServerMock server, final StorageManager storage) {
        final long deadline = System.currentTimeMillis() + 30_000;
        while (storage.reopening() || storage.state() == StorageManager.State.MIGRATING) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("the graves were not loaded within 30 s");
            }
            server.getScheduler().performOneTick();
            try {
                Thread.sleep(5);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }
    }

    /** The plugin's service. Read through reflection so production code needs no test-only getters. */
    protected GraveService service() {
        return field(this.plugin, "service", GraveService.class);
    }

    protected Main main() {
        return this.plugin;
    }

    /** {@link #field} for tests that don't extend this class. */
    public static <T> T fieldOf(final Object owner, final String name, final Class<T> type) {
        return field(owner, name, type);
    }

    protected static <T> T field(final Object owner, final String name, final Class<T> type) {
        // MockBukkit hands out a generated subclass, so walk up the class hierarchy.
        for (Class<?> c = owner.getClass(); c != null; c = c.getSuperclass()) {
            try {
                final Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                return type.cast(field.get(owner));
            } catch (final NoSuchFieldException ignored) {
                // try the superclass
            } catch (final IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalStateException("No field " + name + " on " + owner.getClass());
    }
}
