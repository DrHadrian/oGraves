package de.drhadrian.oGraves.display;

import de.drhadrian.oGraves.config.PluginConfig;
import de.drhadrian.oGraves.grave.Grave;
import de.drhadrian.oGraves.text.Msg;
import de.drhadrian.oGraves.text.Texts;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.translation.Argument;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The floating text above every grave in a loaded chunk: the owner's name and the time left.
 * <p>
 * The text entities are non-persistent: they are never written to disk, so a crash or a removed
 * plugin can't leave orphans behind. They are spawned when a chunk loads and removed when it
 * unloads. The text is translatable, so every player reads it in their own language.
 */
// Not final: tests replace the entity spawning, which MockBukkit can't simulate.
public class DisplayManager {

    /** Above the head (which ends half a block above its block's bottom). */
    private static final double TEXT_Y = 1.75;

    private final Texts texts;
    private final NamespacedKey graveKey;
    private final Map<UUID, Shown> shown = new HashMap<>();
    private PluginConfig config;

    private record Shown(TextDisplay entity, Component text) {
    }

    public DisplayManager(final Plugin plugin, final Texts texts, final PluginConfig config) {
        this.texts = texts;
        this.config = config;
        this.graveKey = new NamespacedKey(plugin, "grave_id");
    }

    public void reload(final PluginConfig newConfig) {
        this.config = newConfig;
    }

    /** Spawns or refreshes the text of a grave whose tombstone is in a loaded chunk. */
    public void show(final Grave grave) {
        if (!this.config.showText() || !grave.placed() || !grave.isActive() || !grave.base().isLoaded()) {
            this.hide(grave.id());
            return;
        }
        final Location base = grave.base().center();
        if (base == null) {
            return;
        }
        final Component text = this.text(grave);
        final Shown current = this.shown.get(grave.id());
        if (current != null && current.entity().isValid()) {
            if (!Objects.equals(current.text(), text)) {
                current.entity().text(text);
                this.shown.put(grave.id(), new Shown(current.entity(), text));
            }
            return;
        }
        if (current != null) {
            current.entity().remove();
        }
        this.shown.put(grave.id(), new Shown(this.spawn(grave.id(), base.add(0, TEXT_Y, 0), text), text));
    }

    public void hide(final UUID graveId) {
        final Shown current = this.shown.remove(graveId);
        if (current != null) {
            current.entity().remove();
        }
    }

    public void hideAll() {
        for (final Shown current : this.shown.values()) {
            current.entity().remove();
        }
        this.shown.clear();
    }

    public Set<UUID> shownIds() {
        return Set.copyOf(this.shown.keySet());
    }

    /** Removes any tagged entity we don't track (left over from a crash or an older version). */
    public void removeStray(final Entity entity) {
        final String raw = entity.getPersistentDataContainer().get(this.graveKey, PersistentDataType.STRING);
        if (raw == null) {
            return;
        }
        final Shown tracked = this.shown.values().stream().filter(s -> s.entity() == entity).findFirst().orElse(null);
        if (tracked == null) {
            entity.remove();
        }
    }

    /** The text: translatable, so each player reads it in their language; numbers use the server language. */
    protected Component text(final Grave grave) {
        return Msg.of("ograves.display.text",
            Argument.string("owner", grave.ownerName()),
            Argument.component("time", this.texts.timeLeft(grave, this.texts.defaultLocale())));
    }

    protected TextDisplay spawn(final UUID graveId, final Location at, final Component text) {
        final World world = at.getWorld();
        final float viewRange = this.config.viewRange();
        return world.spawn(at, TextDisplay.class, e -> {
            e.setPersistent(false);
            e.setInvulnerable(true);
            e.setSilent(true);
            e.getPersistentDataContainer().set(this.graveKey, PersistentDataType.STRING, graveId.toString());
            e.setViewRange(viewRange);
            e.setBillboard(Display.Billboard.CENTER);
            e.setAlignment(TextDisplay.TextAlignment.CENTER);
            e.setLineWidth(200);
            e.setShadowed(true);
            e.setDefaultBackground(true);
            e.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.6f), new AxisAngle4f()));
            e.text(text);
        });
    }

    /** The grave id an entity of ours belongs to, or null. */
    public @Nullable UUID graveIdOf(final Entity entity) {
        final String raw = entity.getPersistentDataContainer().get(this.graveKey, PersistentDataType.STRING);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }
}
