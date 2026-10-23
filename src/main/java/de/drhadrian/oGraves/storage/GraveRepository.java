package de.drhadrian.oGraves.storage;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Active and expired graves. */
public interface GraveRepository {

    CompletableFuture<List<GraveRecord>> findAll();

    /** Inserts or replaces the grave with this id. */
    CompletableFuture<Void> save(GraveRecord grave);

    CompletableFuture<Void> delete(UUID graveId);

    CompletableFuture<Long> count();
}
