package de.drhadrian.oGraves.storage;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.concurrent.CompletionException;

/**
 * Holds the active backend and the storage state. Services reach the repositories through here and
 * ask {@link #writable()} before changing data:
 * <ul>
 *   <li>{@link State#READY}: everything works.</li>
 *   <li>{@link State#LOCKED}: the configured backend couldn't be opened. Nothing falls back to
 *       another backend (that would split the data); features that need storage are off until the
 *       problem is fixed and the plugin is reloaded.</li>
 *   <li>{@link State#MIGRATING}: a storage migration runs; reads work, writes are refused.</li>
 * </ul>
 * Only touched from the global thread.
 */
public final class StorageManager {

    public enum State { READY, LOCKED, MIGRATING }

    private final Logger logger;
    private volatile @Nullable StorageBackend backend;
    private volatile @Nullable StorageSettings settings;
    private volatile State state = State.LOCKED;
    private volatile String lockReason = "storage not opened yet";

    public StorageManager(final Logger logger) {
        this.logger = logger;
    }

    /** Opens the configured backend (blocking). Returns false and enters {@link State#LOCKED} if it can't. */
    public boolean open(final StorageSettings newSettings) {
        this.settings = newSettings;
        final StorageBackend created = StorageBackends.create(newSettings.type(), newSettings, this.logger, false);
        try {
            created.open().join();
        } catch (final CompletionException e) {
            created.close();
            this.backend = null;
            this.state = State.LOCKED;
            this.lockReason = StorageException.reason(e);
            this.logger.error("Could not open " + newSettings.type().displayName() + " storage: " + this.lockReason
                + ". Graves are locked (protected, but nothing can be looted, created or changed; players who die drop their"
                + " items as usual) until this is fixed and the plugin is reloaded. oGraves does not fall back to another storage"
                + " type, that would split the data.");
            return false;
        }
        this.backend = created;
        this.state = State.READY;
        this.lockReason = "";
        this.logger.info("Using " + newSettings.type().displayName() + " storage"
            + (newSettings.type() == StorageType.MYSQL ? " (" + newSettings.mysql().describe() + ")" : "") + ".");
        return true;
    }

    /**
     * Reload: reconnects if the settings changed or the storage is locked. Returns true if a
     * (re)open happened, so the caller reloads its data from the new backend.
     */
    public boolean reopen(final StorageSettings newSettings) {
        if (this.state == State.READY && this.settings != null && this.settings.sameConnection(newSettings)) {
            this.settings = newSettings;
            return false;
        }
        this.close();
        this.open(newSettings);
        return true;
    }

    /**
     * Stays locked without opening anything, e.g. when the settings can't be read. Graves stay
     * protected, nothing can be looted or changed until the plugin is reloaded with valid settings.
     */
    public void lock(final String reason) {
        this.close();
        this.lockReason = reason;
        this.logger.error("Storage not opened: " + reason + ". Graves are locked (protected, but nothing can be looted, created or"
            + " changed) until this is fixed and the plugin is reloaded.");
    }

    /** Finishes queued writes and closes the backend. */
    public void close() {
        if (this.backend != null) {
            this.backend.close();
            this.backend = null;
        }
        this.state = State.LOCKED;
        this.lockReason = "storage closed";
    }

    public State state() {
        return this.state;
    }

    /** Why the storage is locked (empty when it isn't). */
    public String lockReason() {
        return this.lockReason;
    }

    public boolean writable() {
        return this.state == State.READY;
    }

    public boolean locked() {
        return this.state == State.LOCKED;
    }

    /** The active settings, or null before the first open. */
    public @Nullable StorageSettings settings() {
        return this.settings;
    }

    /** The active backend. Throws when locked; check {@link #locked()} first. */
    public StorageBackend backend() {
        if (this.backend == null) {
            throw new IllegalStateException("Storage is locked: " + this.lockReason);
        }
        return this.backend;
    }

    /** Enters the migration write freeze. Only possible while ready. */
    public boolean freeze() {
        if (this.state != State.READY) {
            return false;
        }
        this.state = State.MIGRATING;
        return true;
    }

    public void unfreeze() {
        if (this.state == State.MIGRATING) {
            this.state = State.READY;
        }
    }

    public GraveRepository graves() {
        return this.backend().graves();
    }

    public LootRepository loots() {
        return this.backend().loots();
    }

    public NotificationRepository notifications() {
        return this.backend().notifications();
    }
}
