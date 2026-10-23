package de.drhadrian.oGraves.grave;

import org.jspecify.annotations.Nullable;

import java.util.Locale;

/**
 * How the tombstone is built. The player head always sits on the block above the base.
 */
public enum TombstoneStyle {
    /** A wall post with the head on top (two blocks tall). */
    WALL("wall"),
    /** A top slab (upper half of the block) with the head resting flush on it. */
    SLAB("slab");

    private final String id;

    TombstoneStyle(final String id) {
        this.id = id;
    }

    /** The name used in config.yml and in storage. */
    public String id() {
        return this.id;
    }

    public static @Nullable TombstoneStyle fromId(final String id) {
        final String value = id.trim().toLowerCase(Locale.ROOT);
        for (final TombstoneStyle style : values()) {
            if (style.id.equals(value)) {
                return style;
            }
        }
        return null;
    }
}
