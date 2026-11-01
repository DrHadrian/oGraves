package de.drhadrian.oGraves.config;

import de.drhadrian.oGraves.grave.TombstoneStyle;
import de.drhadrian.oGraves.storage.StorageSettings;
import de.drhadrian.oGraves.storage.StorageType;
import de.drhadrian.oGraves.support.PluginTestBase;
import de.drhadrian.oGraves.support.RecordingLogger;
import org.bukkit.Material;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Wall;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Standard test (guideline §13.1): the bundled config.yml loads without a single warning, with the documented defaults. */
class ConfigDefaultsTest extends PluginTestBase {

    static String bundled() {
        try (InputStream in = ConfigDefaultsTest.class.getClassLoader().getResourceAsStream("config.yml")) {
            assertNotNull(in, "config.yml missing");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static YamlConfiguration yaml() throws Exception {
        final YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(bundled());
        return yaml;
    }

    @Test
    void bundledConfigLoadsWithoutWarnings() throws Exception {
        final RecordingLogger log = new RecordingLogger();
        assertEquals(List.of(), PluginConfig.load(yaml(), log.logger()).problems());
        assertEquals(List.of(), StorageSettings.load(yaml(), new File("build/tmp"), log.logger()).problems());
        assertEquals(List.of(), log.messages(RecordingLogger.Level.WARN));
        assertEquals(List.of(), log.messages(RecordingLogger.Level.ERROR));
    }

    @Test
    void defaultsAreTheDocumentedOnes() throws Exception {
        final PluginConfig config = PluginConfig.load(yaml(), new RecordingLogger().logger());
        assertEquals(Locale.GERMAN, config.defaultLocale());
        assertEquals("Graves", config.prefixName());
        assertEquals(TombstoneStyle.HEADSTONE, config.style());
        assertEquals("stone_brick_wall", config.wallBlock().getKey().getKey());
        assertEquals("stone_brick_slab", config.slabBlock().getKey().getKey());
        assertEquals(180, config.expiryMinutes());
        assertEquals(15, config.warningMinutes());
        assertEquals(3, config.searchRadius());
        assertTrue(config.showText());
        assertTrue(config.notifyLooted() && config.notifyExpiring() && config.notifyExpired() && config.notifyRestored());
        assertTrue(config.lootParticles());
        assertTrue(config.logCoreProtect() && config.logFiles() && config.logHistory());
        assertEquals(0, config.keepDays(), "kept forever");
        assertEquals(StorageType.SQLITE, StorageSettings.load(yaml(), new File("build/tmp"), new RecordingLogger().logger()).type());
        assertEquals("ograves_", StorageSettings.load(yaml(), new File("build/tmp"), new RecordingLogger().logger()).mysql().tablePrefix());
    }

    @Test
    void baseBlocksAreABarrierAWallPostAndATopSlab() throws Exception {
        final YamlConfiguration yaml = yaml();
        final PluginConfig headstone = PluginConfig.load(yaml, new RecordingLogger().logger());
        assertEquals(Material.BARRIER, headstone.baseBlockData().getMaterial(), "the headstone is built around an invisible barrier");
        yaml.set("tombstone.style", "wall");
        final PluginConfig wall = PluginConfig.load(yaml, new RecordingLogger().logger());
        assertInstanceOf(Wall.class, wall.baseBlockData());
        assertTrue(((Wall) wall.baseBlockData()).isUp());
        yaml.set("tombstone.style", "slab");
        final PluginConfig slab = PluginConfig.load(yaml, new RecordingLogger().logger());
        assertInstanceOf(Slab.class, slab.baseBlockData());
        assertEquals(Slab.Type.TOP, ((Slab) slab.baseBlockData()).getType(), "the head rests flush on an upper slab");
    }

    @Test
    void bundledConfigIsAtTheCurrentVersion() throws Exception {
        assertEquals(ConfigFile.CURRENT_VERSION, yaml().getInt(ConfigFile.VERSION_KEY));
    }

    @Test
    void freshCopyNeedsNoUpdate(@TempDir final Path folder) throws Exception {
        final File file = folder.resolve("config.yml").toFile();
        Files.writeString(file.toPath(), bundled());
        final RecordingLogger log = new RecordingLogger();
        final ConfigFile.Result result = new ConfigFile(file, bundled(), log.logger()).update();
        assertTrue(result.readable());
        assertEquals(List.of(), result.problems(), "no unknown or invalid settings");
        assertEquals(List.of(), result.added());
        assertNull(result.backup());
        assertEquals(bundled(), Files.readString(file.toPath()), "the file is not rewritten");
        assertEquals(List.of(), log.messages(RecordingLogger.Level.WARN));
    }

    @Test
    void thePluginStartsWithoutConfigProblems() {
        assertEquals(List.of(), field(this.plugin, "configProblems", List.class));
    }
}
