package de.drhadrian.oGraves.command;

import de.drhadrian.oGraves.grave.Grave;
import de.drhadrian.oGraves.storage.StorageType;
import de.drhadrian.oGraves.support.PluginTestBase;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** {@code storage migrate} on a simulated server, start to finish. */
class StorageCommandsTest extends PluginTestBase {

    private Grave grave;
    private PlayerMock admin;

    @BeforeEach
    void setUpGrave() {
        this.admin = this.server.addPlayer("Admin");
        this.admin.addAttachment(this.plugin, Permissions.STORAGE, true);
        this.world.loadChunk(0, 0);
        final PlayerMock owner = this.server.addPlayer("Owner");
        owner.addAttachment(this.plugin, Permissions.LOOT, true);
        owner.teleport(new Location(this.world, 0.5, 5, 0.5));
        this.server.getPluginManager().callEvent(new PlayerDeathEvent(owner, DamageSource.builder(DamageType.GENERIC).build(),
            new ArrayList<>(List.of(new ItemStack(Material.DIAMOND, 2))), 0, Component.text("died"), true));
        this.grave = this.service().registry().all().iterator().next();
    }

    private StorageCommands commands() {
        return field(this.plugin, "migrations", StorageCommands.class);
    }

    private ConsoleCommandSenderMock console() {
        return (ConsoleCommandSenderMock) this.server.getConsoleSender();
    }

    private static String plain(final Component component) {
        return PlainTextComponentSerializer.plainText().serialize(GlobalTranslator.render(component, Locale.ENGLISH));
    }

    /**
     * Ticks the server until {@code target} (a mock's next message) got a message containing {@code text}; returns every
     * message seen. (MockBukkit's console keeps only the key of translatable messages, a player
     * mock keeps the component, so content is checked through a player.)
     */
    private List<String> waitFor(final Supplier<Component> target, final String text) throws InterruptedException {
        final List<String> seen = new ArrayList<>();
        final long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            this.server.getScheduler().performOneTick();
            Component next;
            while ((next = target.get()) != null) {
                seen.add(plain(next));
            }
            if (seen.stream().anyMatch(m -> m.contains(text))) {
                return seen;
            }
            Thread.sleep(10);
        }
        return fail("No message containing '" + text + "', got " + seen);
    }

    private File yamlGraves() {
        return new File(this.plugin.getDataFolder(), "data/graves.yml");
    }

    @Test
    void sameTypeIsRefused() throws InterruptedException {
        this.commands().migrate(this.admin, StorageType.SQLITE, StorageType.SQLITE, false);
        this.waitFor(this.admin::nextComponentMessage, "Source and target storage are the same.");
    }

    @Test
    void unconfiguredMysqlIsRefused() throws InterruptedException {
        this.plugin.getConfig().set("storage.mysql.host", "");
        this.plugin.saveConfig();
        this.reloadAndWait();
        this.commands().migrate(this.admin, StorageType.SQLITE, StorageType.MYSQL, false);
        this.waitFor(this.admin::nextComponentMessage, "MySQL/MariaDB is not configured.");
    }

    @Test
    void copiesToAnEmptyTargetWithoutAskingThenSwitches() throws InterruptedException {
        this.commands().migrate(this.admin, StorageType.SQLITE, StorageType.YAML, false);
        final List<String> messages = this.waitFor(this.admin::nextComponentMessage, "Copied and verified");
        assertTrue(messages.stream().anyMatch(m -> m.contains("Copying data from SQLite to YAML")), messages.toString());
        assertTrue(messages.stream().anyMatch(m -> m.contains("Copied and verified 1 records.") && m.contains("Switch to YAML now")),
            messages.toString());
        assertTrue(YamlConfiguration.loadConfiguration(this.yamlGraves()).contains(this.grave.id().toString()));
        assertTrue(this.service().storage().writable(), "writes are unfrozen");

        // what the "switch now" button does
        this.plugin.getConfig().set("storage.type", "yaml");
        this.plugin.saveConfig();
        this.reloadAndWait();
        assertEquals(StorageType.YAML, this.service().storage().backend().type());
        assertNotNull(this.service().registry().byId(this.grave.id()), "the grave now comes from YAML");
    }

    @Test
    void targetWithDataNeedsConfirmation() throws InterruptedException {
        this.commands().migrate(this.admin, StorageType.SQLITE, StorageType.YAML, false);
        this.waitFor(this.admin::nextComponentMessage, "Copied and verified");
        this.service().remove(this.console(), this.grave); // SQLite now keeps it as removed (history), YAML still has it active

        // The console can't see dialogs: it gets the warning and repeats the command with "confirm".
        this.commands().migrate(this.console(), StorageType.SQLITE, StorageType.YAML, false);
        final List<String> asked = this.waitFor(this.console()::nextComponentMessage, "ograves.storage.confirm-console");
        assertTrue(asked.contains("ograves.storage.confirm-body"), asked.toString());
        assertEquals("active", YamlConfiguration.loadConfiguration(this.yamlGraves()).getString(this.grave.id() + ".state"), "nothing replaced yet");

        this.commands().migrate(this.console(), StorageType.SQLITE, StorageType.YAML, true);
        this.waitFor(this.console()::nextComponentMessage, "ograves.storage.finished");
        assertEquals("removed", YamlConfiguration.loadConfiguration(this.yamlGraves()).getString(this.grave.id() + ".state"), "replaced after confirm");
        final File[] backups = new File(this.plugin.getDataFolder(), "backups").listFiles();
        assertNotNull(backups);
        assertTrue(java.util.Arrays.stream(backups).anyMatch(f -> f.getName().startsWith("yaml-before-migration-")), "target backed up");
    }

    @Test
    void migratingIntoTheActiveBackendReloadsIt() throws InterruptedException {
        this.commands().migrate(this.admin, StorageType.SQLITE, StorageType.YAML, false);
        this.waitFor(this.admin::nextComponentMessage, "Copied and verified");
        this.plugin.getConfig().set("storage.type", "yaml");
        this.plugin.saveConfig();
        this.reloadAndWait();
        this.service().remove(this.console(), this.grave); // YAML (active) is now empty, SQLite still has the grave

        this.commands().migrate(this.admin, StorageType.SQLITE, StorageType.YAML, true);
        this.waitFor(this.admin::nextComponentMessage, "Copied and verified 1 records.");
        awaitGravesLoaded(this.server, this.service().storage());
        assertNotNull(this.service().registry().byId(this.grave.id()), "the active backend was reloaded with the copied data");
    }
}
