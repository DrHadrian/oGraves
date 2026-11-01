package de.drhadrian.oGraves.config;

import de.drhadrian.oGraves.support.RecordingLogger;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Updating an admin's config.yml: new settings, older layouts, typos and broken files. */
class ConfigFileTest {

    @TempDir
    Path folder;
    private final RecordingLogger log = new RecordingLogger();

    private File file() {
        return this.folder.resolve("config.yml").toFile();
    }

    private ConfigFile.Result update() {
        return new ConfigFile(this.file(), ConfigDefaultsTest.bundled(), this.log.logger()).update();
    }

    private void write(final String text) throws Exception {
        Files.writeString(this.file().toPath(), text);
    }

    private String read() throws Exception {
        return Files.readString(this.file().toPath());
    }

    private YamlConfiguration yaml() throws Exception {
        final YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(this.read());
        return yaml;
    }

    @Test
    void missingFileIsCreatedFromTheBundledOne() throws Exception {
        final ConfigFile.Result result = this.update();
        assertTrue(result.readable());
        assertEquals(ConfigDefaultsTest.bundled(), this.read());
        assertEquals(List.of(), result.problems());
    }

    @Test
    void missingSettingsAreAddedWithTheirCommentAndValuesStay() throws Exception {
        this.write("""
            # my own note
            config-version: 2
            prefix-name: Markt # inline
            expiry:
              minutes: 60
            """);
        final ConfigFile.Result result = this.update();
        assertTrue(result.added().contains("display.view-range"), result.added().toString());
        assertTrue(result.added().contains("storage.mysql.properties"), "empty sections are added too");
        assertFalse(result.added().contains("prefix-name"));
        assertNull(result.backup(), "nothing was migrated, so no backup");
        final YamlConfiguration yaml = this.yaml();
        assertEquals("Markt", yaml.getString("prefix-name"));
        assertEquals(60, yaml.getInt("expiry.minutes"));
        assertEquals(15, yaml.getInt("expiry.warning-minutes"));
        assertTrue(yaml.isConfigurationSection("storage.mysql.properties"));
        final String text = this.read();
        assertTrue(text.contains("# my own note"), text);
        assertTrue(text.contains("# inline"), text);
        assertTrue(text.contains("# View range multiplier for the floating text"), "the bundled comment comes with the new setting:\n" + text);

        assertEquals(List.of(), this.update().added(), "a second run finds nothing to add");
    }

    @Test
    void unknownSettingsAreReportedButKept() throws Exception {
        this.write(ConfigDefaultsTest.bundled() + "\nexpiry-time:\n  hours: 5\n");
        final ConfigFile.Result result = this.update();
        assertEquals(1, result.problems().size(), "only the top unknown key is reported: " + result.problems());
        final ConfigProblem problem = result.problems().getFirst();
        assertEquals(ConfigProblem.Kind.UNKNOWN, problem.kind());
        assertEquals("expiry-time", problem.key());
        assertEquals(List.of(problem.message()), this.log.messages(RecordingLogger.Level.WARN));
        assertEquals(5, this.yaml().getInt("expiry-time.hours"), "the admin's text is left alone");
    }

    @Test
    void driverOptionsAreNotSettings() throws Exception {
        this.write(ConfigDefaultsTest.bundled().replace("properties: {}", "properties:\n      characterEncoding: utf8"));
        assertEquals(List.of(), this.update().problems());
    }

    @Test
    void unreadableFileIsNeverOverwritten() throws Exception {
        final String broken = "prefix-name: [unclosed\nexpiry: : :\n";
        this.write(broken);
        final ConfigFile.Result result = this.update();
        assertFalse(result.readable());
        assertEquals(ConfigProblem.Kind.UNREADABLE, result.problems().getFirst().kind());
        assertEquals(broken, this.read());
        assertThrows(InvalidConfigurationException.class, () ->
            new ConfigFile(this.file(), ConfigDefaultsTest.bundled(), this.log.logger()).set("storage.type", "yaml"));
        assertEquals(broken, this.read(), "set() doesn't overwrite it either");
    }

    @Test
    void newerFileIsReadButReported() throws Exception {
        this.write(ConfigDefaultsTest.bundled().replace("config-version: " + ConfigFile.CURRENT_VERSION, "config-version: 7"));
        final ConfigFile.Result result = this.update();
        assertTrue(result.readable());
        assertEquals(ConfigProblem.Kind.NEWER, result.problems().getFirst().kind());
        assertEquals(7, this.yaml().getInt(ConfigFile.VERSION_KEY), "never downgraded");
    }

    @Test
    void invalidVersionIsReportedAndNotMigrated() throws Exception {
        this.write(ConfigDefaultsTest.bundled().replace("config-version: " + ConfigFile.CURRENT_VERSION, "config-version: latest"));
        final ConfigFile.Result result = this.update();
        assertEquals(ConfigProblem.Kind.INVALID, result.problems().getFirst().kind());
        assertNull(result.backup());
    }

    /** A 1.0/1.1 file: integrations.coreprotect becomes logging.coreprotect, the other logging options are added. */
    @Test
    void version1MovesTheCoreProtectSwitchIntoLogging() throws Exception {
        this.write("""
            config-version: 1
            prefix-name: Gräber
            integrations:
              # Log the tombstone blocks in CoreProtect
              coreprotect: false
            """);
        final ConfigFile.Result result = this.update();
        assertTrue(result.readable());
        assertNotNull(result.backup(), "backed up before the update");
        assertEquals(List.of(), result.problems(), "integrations is not reported as unknown: it was migrated");
        final YamlConfiguration yaml = this.yaml();
        assertEquals(2, yaml.getInt(ConfigFile.VERSION_KEY));
        assertFalse(yaml.contains("integrations"));
        assertFalse(yaml.getBoolean("logging.coreprotect", true), "the admin's choice is kept");
        assertTrue(yaml.getBoolean("logging.files"));
        assertTrue(yaml.getBoolean("logging.history"));
        assertEquals(0, yaml.getInt("logging.keep-days", -1));
        assertEquals("Gräber", yaml.getString("prefix-name"));
        assertTrue(this.read().contains("# Log graves to CoreProtect when it is installed"), "the new comments come along:\n" + this.read());
    }

    @Test
    void version1WithoutTheCoreProtectSwitchGetsTheDefaults() throws Exception {
        this.write("config-version: 1\nprefix-name: Gräber\n");
        this.update();
        final YamlConfiguration yaml = this.yaml();
        assertTrue(yaml.getBoolean("logging.coreprotect"));
        assertFalse(yaml.contains("integrations"));
    }

    /** A hand-made file without config-version: backed up, stamped with the current version, values kept. */
    @Test
    void fileWithoutVersionIsBackedUpAndStamped() throws Exception {
        this.write("prefix-name: Gräber\nexpiry:\n  minutes: 90\n");
        final ConfigFile.Result result = this.update();
        assertTrue(result.readable());
        assertNotNull(result.backup(), "backed up before the update");
        assertTrue(this.folder.resolve(result.backup()).toFile().isFile());
        final YamlConfiguration yaml = this.yaml();
        assertEquals(ConfigFile.CURRENT_VERSION, yaml.getInt(ConfigFile.VERSION_KEY));
        assertEquals("Gräber", yaml.getString("prefix-name"));
        assertEquals(90, yaml.getInt("expiry.minutes"));
        assertEquals("sqlite", yaml.getString("storage.type"), "missing settings added");
    }

    @Test
    void setKeepsComments() throws Exception {
        this.update();
        new ConfigFile(this.file(), ConfigDefaultsTest.bundled(), this.log.logger()).set("storage.type", "yaml");
        assertEquals("yaml", this.yaml().getString("storage.type"));
        assertTrue(this.read().contains("# yaml, sqlite or mysql"));
    }
}
