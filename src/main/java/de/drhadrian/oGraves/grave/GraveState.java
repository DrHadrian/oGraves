package de.drhadrian.oGraves.grave;

import org.jspecify.annotations.Nullable;

/** Where a grave is in its life. */
public enum GraveState {
    /** In the world; the owner and trusted players can loot it until it expires. */
    ACTIVE("active"),
    /** Its time ran out: the tombstone is gone, the items are kept for staff ({@code /grave restore}). */
    EXPIRED("expired");

    private final String id;

    GraveState(final String id) {
        this.id = id;
    }

    /** The stored name. */
    public String id() {
        return this.id;
    }

    public static @Nullable GraveState fromId(final String id) {
        for (final GraveState state : values()) {
            if (state.id.equals(id)) {
                return state;
            }
        }
        return null;
    }
}
