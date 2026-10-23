package de.drhadrian.oGraves.grave;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Method;

/**
 * Logs tombstone blocks in CoreProtect, as the user {@value #USER}, so a rollback knows the blocks
 * and doesn't destroy or duplicate graves. CoreProtect is optional and reached through reflection
 * (its public API v10+), so oGraves has no compile or load dependency on it.
 */
public final class CoreProtectHook {

    public static final String USER = "#ograves";
    /** The oldest CoreProtect API version with the methods used here. */
    public static final int MIN_API = 10;

    /** What the hook is doing, for the integrations health check. */
    public enum State {
        /** CoreProtect is not installed (or not enabled). */
        ABSENT,
        /** Logging is switched off in config.yml. */
        DISABLED,
        /** Logging works. */
        ACTIVE,
        /** CoreProtect is there, but its API couldn't be used. */
        FAILED
    }

    private final Logger logger;
    private State state = State.ABSENT;
    private String detail = "";
    private @Nullable Object api;
    private @Nullable Method logPlacement;
    private @Nullable Method logRemoval;

    public CoreProtectHook(final Logger logger) {
        this.logger = logger;
    }

    /** (Re)connects to CoreProtect; called on enable and reload. */
    public void connect(final PluginManager plugins, final boolean enabled) {
        this.api = null;
        this.logPlacement = null;
        this.logRemoval = null;
        final Plugin plugin = plugins.getPlugin("CoreProtect");
        if (plugin == null || !plugin.isEnabled()) {
            this.state = State.ABSENT;
            this.detail = "";
            return;
        }
        this.detail = plugin.getPluginMeta().getVersion();
        if (!enabled) {
            this.state = State.DISABLED;
            return;
        }
        try {
            final Object found = plugin.getClass().getMethod("getAPI").invoke(plugin);
            final boolean apiEnabled = (Boolean) found.getClass().getMethod("isEnabled").invoke(found);
            final int version = (Integer) found.getClass().getMethod("APIVersion").invoke(found);
            if (!apiEnabled) {
                this.fail("the CoreProtect API is disabled in CoreProtect's config.yml (api-enabled)");
                return;
            }
            if (version < MIN_API) {
                this.fail("CoreProtect API version " + version + " is too old, " + MIN_API + " or newer is needed");
                return;
            }
            this.logPlacement = found.getClass().getMethod("logPlacement", String.class, Location.class, Material.class, BlockData.class);
            this.logRemoval = found.getClass().getMethod("logRemoval", String.class, Location.class, Material.class, BlockData.class);
            this.api = found;
            this.state = State.ACTIVE;
            this.logger.info("Logging tombstone blocks in CoreProtect " + this.detail + " as " + USER + ".");
        } catch (final ReflectiveOperationException | RuntimeException | LinkageError e) {
            this.fail(e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage()));
        }
    }

    private void fail(final String reason) {
        this.state = State.FAILED;
        this.api = null;
        this.logger.warn("CoreProtect is installed, but tombstone blocks can't be logged there: " + reason + ".");
        this.detail = reason;
    }

    public State state() {
        return this.state;
    }

    /** The CoreProtect version, or why it failed. */
    public String detail() {
        return this.detail;
    }

    /** A block was placed by a grave (or put back when a grave went away). */
    public void placed(final Location location, final BlockData data) {
        this.call(this.logPlacement, location, data);
    }

    /** A block was removed by a grave (the original block under a new tombstone, or the tombstone itself). */
    public void removed(final Location location, final BlockData data) {
        this.call(this.logRemoval, location, data);
    }

    private void call(final @Nullable Method method, final Location location, final BlockData data) {
        final Object target = this.api;
        if (method == null || target == null || data.getMaterial().isAir()) {
            return;
        }
        try {
            method.invoke(target, USER, location, data.getMaterial(), data);
        } catch (final ReflectiveOperationException | RuntimeException e) {
            this.fail("logging failed: " + e.getClass().getSimpleName());
        }
    }
}
