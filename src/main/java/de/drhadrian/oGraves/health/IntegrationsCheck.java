package de.drhadrian.oGraves.health;

import de.drhadrian.oGraves.grave.CoreProtectHook;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.translation.Argument;

/** Optional plugins oGraves works with: CoreProtect (logging tombstone blocks). */
public final class IntegrationsCheck implements HealthCheck {

    private final String namespace;
    private final CoreProtectHook coreProtect;

    public IntegrationsCheck(final String namespace, final CoreProtectHook coreProtect) {
        this.namespace = namespace;
        this.coreProtect = coreProtect;
    }

    @Override
    public String id() {
        return "integrations";
    }

    @Override
    public Result run() {
        final String key = this.namespace + ".status.coreprotect-" + this.coreProtect.state().name().toLowerCase(java.util.Locale.ROOT);
        final Component value = Component.translatable(key, Argument.string("detail", this.coreProtect.detail()));
        if (this.coreProtect.state() == CoreProtectHook.State.FAILED) {
            return Result.warn(value, Component.translatable(this.namespace + ".status.coreprotect-failed-reason"));
        }
        return Result.ok(value);
    }
}
