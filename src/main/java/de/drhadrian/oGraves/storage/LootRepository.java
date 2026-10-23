package de.drhadrian.oGraves.storage;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** The loot log. */
public interface LootRepository {

    /** Appends an entry; the storage assigns its id. */
    CompletableFuture<Void> add(LootRecord entry);

    /** Entries where the player is the grave owner or the one who took the items, newest first. Pages start at 1. */
    CompletableFuture<List<LootRecord>> ofPlayer(UUID player, int page, int pageSize);

    CompletableFuture<Long> count();
}
