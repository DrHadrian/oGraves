package de.drhadrian.oGraves.log;

import de.drhadrian.oGraves.command.Permissions;
import de.drhadrian.oGraves.grave.Grave;
import de.drhadrian.oGraves.support.PluginTestBase;
import de.drhadrian.oGraves.support.RecordingLogger;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every grave action writes one line, with the real actor or #oGraves, after it succeeded; refused actions write nothing. */
class GraveActionLogTest extends PluginTestBase {

    @TempDir
    Path folder;

    private ActionLog log;
    private PlayerMock owner;

    @BeforeEach
    void setUp() {
        this.world.loadChunk(0, 0);
        this.owner = this.server.addPlayer("Owner");
        this.owner.addAttachment(this.plugin, Permissions.LOOT, true);
        this.owner.teleport(new Location(this.world, 0.5, 5, 0.5));
        this.log = new ActionLog(this.folder, ZoneId.systemDefault(), new RecordingLogger().logger(), id -> "world");
        this.log.enabled(true);
        this.service().actionLog(this.log);
    }

    private Grave die(final List<ItemStack> drops) {
        this.server.getPluginManager().callEvent(new PlayerDeathEvent(this.owner, DamageSource.builder(DamageType.GENERIC).build(),
            new ArrayList<>(drops), 7, Component.text("died"), true));
        return this.service().registry().all().stream().findFirst().orElse(null);
    }

    /** Closes the log (so every queued line is written) and returns today's lines. */
    private List<String> lines() throws IOException {
        this.log.close();
        final Path file = this.folder.resolve(LocalDate.now(ZoneId.systemDefault()) + ".log");
        return Files.isRegularFile(file) ? Files.readAllLines(file) : List.of();
    }

    private static String line(final List<String> lines, final String action) {
        return lines.stream().filter(l -> l.contains(" oGraves " + action + " ")).findFirst()
            .orElseThrow(() -> new AssertionError("no " + action + " in " + lines));
    }

    @Test
    void creatingAndLootingAGrave() throws IOException {
        final Grave grave = this.die(List.of(new ItemStack(Material.DIAMOND, 3), new ItemStack(Material.DIAMOND, 2)));
        this.service().quickLoot(this.owner, grave);
        final List<String> lines = this.lines();
        final String created = line(lines, "GRAVE_CREATED");
        assertTrue(created.contains(" actor=Owner uuid=" + this.owner.getUniqueId() + " world=world x=0 y=5 z=0 grave=" + grave.id()
            + " owner=Owner owner-uuid=" + this.owner.getUniqueId() + " items=\"5x minecraft:diamond\" xp=7"), created);
        final String looted = line(lines, "GRAVE_LOOTED");
        assertTrue(looted.endsWith(" kind=owner items=\"5x minecraft:diamond\" xp=7 emptied=true"), looted);
        assertTrue(lines.indexOf(created) < lines.indexOf(looted), "in order");
    }

    @Test
    void expiryIsLoggedAsOGravesWithWhatIsKeptForTheStaff() throws IOException {
        final Grave grave = this.die(List.of(new ItemStack(Material.DIAMOND)));
        grave.expiresAt(System.currentTimeMillis() - 1);
        this.service().tick();
        final String expired = line(this.lines(), "GRAVE_EXPIRED");
        assertTrue(expired.contains(" actor=#oGraves world=world"), "no uuid for #oGraves: " + expired);
        assertTrue(expired.endsWith(" items=\"1x minecraft:diamond\" xp=7"), expired);
    }

    @Test
    void removingAndRestoringNameTheStaffAndTheReceiver() throws IOException {
        final Grave first = this.die(List.of(new ItemStack(Material.DIAMOND)));
        final PlayerMock staff = this.server.addPlayer("Staff");
        staff.addAttachment(this.plugin, Permissions.REMOVE, true);
        staff.addAttachment(this.plugin, Permissions.RESTORE, true);
        this.service().remove(staff, first);
        this.owner.teleport(new Location(this.world, 4.5, 5, 0.5));
        final Grave second = this.die(List.of(new ItemStack(Material.EMERALD, 4)));
        this.service().restore(staff, second, this.owner);
        final List<String> lines = this.lines();
        final String removed = line(lines, "GRAVE_REMOVED");
        assertTrue(removed.contains(" actor=Staff uuid=" + staff.getUniqueId()), removed);
        assertTrue(removed.endsWith(" reason=remove items=\"1x minecraft:diamond\" xp=7"), removed);
        final String restored = line(lines, "GRAVE_RESTORED");
        assertTrue(restored.contains(" actor=Staff "), restored);
        assertTrue(restored.contains(" receiver=Owner receiver-uuid=" + this.owner.getUniqueId() + " from=grave items=\"4x minecraft:emerald\" xp=7"
            + " dropped=nothing"), restored);
    }

    @Test
    void aDeathWithoutRoomIsLoggedWithTheDroppedItems() throws IOException {
        // Fill everything around the death spot with chests, so there is no free spot.
        for (int x = -4; x <= 4; x++) {
            for (int y = 1; y <= 20; y++) {
                for (int z = -4; z <= 4; z++) {
                    this.world.getBlockAt(x, y, z).setType(Material.CHEST);
                }
            }
        }
        assertEquals(null, this.die(List.of(new ItemStack(Material.DIAMOND, 2))));
        final String line = line(this.lines(), "GRAVE_NOT_CREATED");
        assertTrue(line.contains(" actor=Owner "), line);
        assertTrue(line.endsWith(" reason=no-room dropped=\"2x minecraft:diamond\""), line);
    }

    @Test
    void refusedActionsWriteNothing() throws IOException {
        final Grave grave = this.die(List.of(new ItemStack(Material.DIAMOND)));
        final PlayerMock stranger = this.server.addPlayer("Stranger");
        stranger.addAttachment(this.plugin, Permissions.LOOT, true);
        this.service().quickLoot(stranger, grave);
        this.service().remove(stranger, grave); // no permission
        final List<String> lines = this.lines();
        assertEquals(1, lines.size(), "only the creation: " + lines);
    }

    @Test
    void turnedOffNothingIsWrittenAndTheActionsStillWork() throws IOException {
        this.plugin.getConfig().set("logging.files", false);
        this.plugin.saveConfig();
        this.plugin.reload();
        this.log.enabled(false); // what reload does with the plugin's own log
        final Grave grave = this.die(List.of(new ItemStack(Material.DIAMOND)));
        this.service().quickLoot(this.owner, grave);
        assertTrue(this.service().registry().isEmpty(), "looted as usual");
        assertEquals(List.of(), this.lines());
        try (Stream<Path> files = Files.list(this.folder)) {
            assertFalse(files.findAny().isPresent(), "no file at all");
        }
    }

    @Test
    void thePluginWritesItsOwnDailyFile() throws IOException {
        this.service().actionLog(fieldOf(this.plugin, "actionLog", ActionLog.class));
        this.die(List.of(new ItemStack(Material.DIAMOND)));
        fieldOf(this.plugin, "actionLog", ActionLog.class).close();
        final Path file = this.plugin.getDataFolder().toPath().resolve("logs").resolve(LocalDate.now(ZoneId.systemDefault()) + ".log");
        assertTrue(Files.readString(file).contains(" oGraves GRAVE_CREATED actor=Owner "), Files.readString(file));
    }
}
