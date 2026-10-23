package de.drhadrian.oGraves.support;

import de.drhadrian.oGraves.Main;
import de.drhadrian.oGraves.grave.GraveService;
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
