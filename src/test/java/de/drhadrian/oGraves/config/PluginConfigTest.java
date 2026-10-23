package de.drhadrian.oGraves.config;

import de.drhadrian.oGraves.grave.TombstoneStyle;
import de.drhadrian.oGraves.support.PluginTestBase;
import de.drhadrian.oGraves.support.RecordingLogger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Invalid config values fall back to their default with a warning naming the key, the value and the default. */
class PluginConfigTest extends PluginTestBase {

    private static YamlConfiguration bundled() throws Exception {
        final YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(ConfigDefaultsTest.bundled());
        return yaml;
    }

    private static List<String> keys(final PluginConfig config) {
        return config.problems().stream().map(ConfigProblem::key).toList();
    }

    @Test
    void invalidValuesFallBackToTheirDefaults() throws Exception {
        final YamlConfiguration yaml = bundled();
        yaml.set("tombstone.style", "tower");
        yaml.set("tombstone.wall-block", "stone");
        yaml.set("tombstone.slab-block", "not a block");
        yaml.set("tombstone.search-radius", 20);
        yaml.set("expiry.minutes", 0);
        yaml.set("display.view-range", "far");
        yaml.set("notifications.looted", "yes");
        yaml.set("prefix-name", "");
        yaml.set("default-locale", "deutsch!");
        final RecordingLogger log = new RecordingLogger();
        final PluginConfig config = PluginConfig.load(yaml, log.logger());

        assertEquals(TombstoneStyle.HEADSTONE, config.style());
        assertEquals("stone_brick_wall", config.wallBlock().getKey().getKey());
        assertEquals("stone_brick_slab", config.slabBlock().getKey().getKey());
        assertEquals(3, config.searchRadius());
        assertEquals(180, config.expiryMinutes());
        assertEquals(0.5f, config.viewRange());
        assertTrue(config.notifyLooted());
        assertEquals("Graves", config.prefixName());
        assertEquals(Locale.GERMAN, config.defaultLocale());
        assertEquals(List.of("default-locale", "prefix-name", "tombstone.style", "tombstone.wall-block", "tombstone.slab-block",
            "expiry.minutes", "tombstone.search-radius", "display.view-range", "notifications.looted"), keys(config));
        assertEquals(config.problems().size(), log.messages(RecordingLogger.Level.WARN).size(), "every problem is logged");
        assertTrue(log.messages(RecordingLogger.Level.WARN).getFirst().contains("default-locale"));
    }

    @Test
    void otherWallsAndSlabsAreAccepted() throws Exception {
        final YamlConfiguration yaml = bundled();
        yaml.set("tombstone.style", "SLAB");
        yaml.set("tombstone.wall-block", "minecraft:cobblestone_wall");
        yaml.set("tombstone.slab-block", "deepslate_tile_slab");
        final PluginConfig config = PluginConfig.load(yaml, new RecordingLogger().logger());
        assertEquals(List.of(), config.problems());
        assertEquals(TombstoneStyle.SLAB, config.style());
        assertEquals("cobblestone_wall", config.wallBlock().getKey().getKey());
        assertEquals("deepslate_tile_slab", config.slabBlock().getKey().getKey());
    }

    @Test
    void theWarningMustComeBeforeExpiry() throws Exception {
        final YamlConfiguration yaml = bundled();
        yaml.set("expiry.minutes", 10);
        yaml.set("expiry.warning-minutes", 10);
        final PluginConfig config = PluginConfig.load(yaml, new RecordingLogger().logger());
        assertEquals(10, config.expiryMinutes());
        assertEquals(9, config.warningMinutes());
        assertEquals(List.of("expiry.warning-minutes"), keys(config));

        yaml.set("expiry.minutes", 1);
        yaml.set("expiry.warning-minutes", 0);
        final PluginConfig noWarning = PluginConfig.load(yaml, new RecordingLogger().logger());
        assertEquals(0, noWarning.warningMinutes());
        assertFalse(noWarning.problems().stream().anyMatch(p -> p.key().startsWith("expiry")));
    }

    @Test
    void anInvalidConfigShowsUpInTheStatusChecksAfterAReload() {
        this.plugin.getConfig().set("expiry.minutes", -5);
        this.plugin.saveConfig();
        this.plugin.reload();
        final List<?> problems = field(this.plugin, "configProblems", List.class);
        assertEquals(1, problems.size());
        assertEquals("expiry.minutes", ((ConfigProblem) problems.getFirst()).key());
    }
}
