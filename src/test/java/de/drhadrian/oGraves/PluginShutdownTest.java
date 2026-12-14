package de.drhadrian.oGraves;

import de.drhadrian.oGraves.storage.StorageManager;
import de.drhadrian.oGraves.support.PluginTestBase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Disabling the plugin: one step that fails must not skip the rest, above all closing the storage. */
class PluginShutdownTest extends PluginTestBase {

    @Test
    void aFailingStepStillClosesTheStorage() {
        final StorageManager storage = this.service().storage();
        assertTrue(storage.writable());
        this.plugin.failHideAll = true; // what Folia's shutdown thread did when the displays were removed
        assertDoesNotThrow(() -> this.server.getPluginManager().disablePlugin(this.plugin));
        assertEquals(StorageManager.State.LOCKED, storage.state(), "closed although the display step failed");
        assertEquals("storage closed", storage.lockReason());
    }

    @Test
    void aNormalDisableClosesEverything() {
        final StorageManager storage = this.service().storage();
        this.server.getPluginManager().disablePlugin(this.plugin);
        assertEquals("storage closed", storage.lockReason());
        assertTrue(this.plugin.shownTexts.isEmpty());
    }
}
