package de.drhadrian.oGraves.storage;

import java.util.UUID;

/**
 * A grave as stored. {@code x/y/z} is the tombstone's base block; the head sits on the block above.
 *
 * @param style          {@code wall} or {@code slab}
 * @param placedBase     block data of the base block this grave placed (kept, so a config change never affects existing graves)
 * @param originalBase   block data that was at the base position before, restored when the grave goes away
 * @param originalHead   block data that was at the head position before
 * @param contents       the items, encoded by {@code GraveItems}
 * @param xp             experience points stored in the grave
 * @param state          {@code active} (in the world) or {@code expired} (kept for staff)
 * @param placed         true while the tombstone blocks are in the world
 * @param warned         true once the "expires soon" warning was sent
 * @param trusted        players allowed to loot it besides the owner, {@code uuid=name} joined with {@code ;}
 */
public record GraveRecord(
    UUID id, UUID owner, String ownerName,
    UUID world, String worldName, int x, int y, int z,
    String style, String placedBase, String originalBase, String originalHead,
    byte[] contents, int xp,
    long createdAt, long expiresAt,
    String state, boolean placed, boolean warned, String trusted
) {
}
