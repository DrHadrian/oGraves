package de.drhadrian.oGraves.log;

import de.drhadrian.oGraves.grave.BlockPos;
import de.drhadrian.oGraves.support.PluginTestBase;
import de.drhadrian.oGraves.support.RecordingLogger;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shared log line format (o-plugin-logging), the daily files and their clean-up. */
class ActionLogTest extends PluginTestBase {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    @TempDir
    Path folder;

    private ActionLog log;
    private final UUID worldId = UUID.randomUUID();

    @BeforeEach
    void createLog() {
        this.log = new ActionLog(this.folder, BERLIN, new RecordingLogger().logger(), id -> id.equals(this.worldId) ? "world_nether" : null);
        this.log.enabled(true);
    }

    @Test
    void aLineHasTimePluginActionActorPlaceAndFields() {
        final String line = this.log.automatic("GRAVE_REMOVED").at(new BlockPos(this.worldId, -8, 70, 311))
            .with("grave", "17").player("owner", "Alex", null).with("reason", "purge").line();
        assertTrue(line.matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\+0[12]:00 oGraves GRAVE_REMOVED actor=#oGraves "
            + "world=world_nether x=-8 y=70 z=311 grave=17 owner=Alex reason=purge"), line);
    }

    @Test
    void aPlayerActorComesWithTheirUuidAndAMissingWorldWithItsId() {
        final PlayerMock steve = this.server.addPlayer("Steve");
        final UUID unknown = UUID.randomUUID();
        final String line = this.log.entry("GRAVE_LOOTED", steve).at(new BlockPos(unknown, 1, 2, 3)).line();
        assertTrue(line.endsWith(" oGraves GRAVE_LOOTED actor=Steve uuid=" + steve.getUniqueId() + " world=" + unknown + " x=1 y=2 z=3"), line);
        assertEquals("Steve", ActionLog.actorName(steve));
        assertEquals("#oGraves", ActionLog.actorName(this.server.getConsoleSender()));
        assertTrue(this.log.entry("X", this.server.getConsoleSender()).line().endsWith(" oGraves X actor=#oGraves"), "no uuid for #oGraves");
    }

    @Test
    void valuesWithSpacesQuotesOrEqualsAreQuotedAndEscaped() {
        final String line = this.log.automatic("A").with("plain", "abc-1.2_x").with("spaced", "two words")
            .with("tricky", "say \"hi\" c:\\d\r\ne=f").with("empty", "").line();
        assertTrue(line.endsWith(" plain=abc-1.2_x spaced=\"two words\" tricky=\"say \\\"hi\\\" c:\\\\d  e=f\" empty=\"\""), line);
    }

    @Test
    void playerTextIsCutTo100Characters() {
        final String line = this.log.automatic("A").text("name", "x".repeat(150)).line();
        assertTrue(line.endsWith(" name=" + "x".repeat(100)), line);
    }

    @Test
    void itemsAreAddedUpPerItemInPlainEnglish() {
        final String line = this.log.automatic("A")
            .items("contents", List.of(new ItemStack(Material.OAK_LOG, 64), new ItemStack(Material.DIAMOND), new ItemStack(Material.OAK_LOG, 3)))
            .items("none", List.of()).items("paid", 3, new ItemStack(Material.DIAMOND)).line();
        assertTrue(line.endsWith(" contents=\"67x minecraft:oak_log, 1x minecraft:diamond\" none=nothing paid=\"3x minecraft:diamond\""), line);
    }

    @Test
    void linesGoToTheFileOfTheirDayInOrder() throws Exception {
        this.log.automatic("FIRST").write();
        this.log.automatic("SECOND").write();
        this.log.close();
        final Path file = this.folder.resolve(LocalDate.now(BERLIN) + ".log");
        final List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(2, lines.size(), lines.toString());
        assertTrue(lines.get(0).endsWith(" FIRST actor=#oGraves"));
        assertTrue(lines.get(1).endsWith(" SECOND actor=#oGraves"));
    }

    @Test
    void turnedOffNothingIsWritten() {
        this.log.enabled(false);
        this.log.automatic("A").write();
        this.log.close();
        assertFalse(Files.exists(this.folder.resolve(LocalDate.now(BERLIN) + ".log")));
    }

    @Test
    void oldDailyFilesAreDeletedAndNothingElse() throws Exception {
        final LocalDate today = LocalDate.now(BERLIN);
        final Path old = this.folder.resolve(today.minusDays(8) + ".log");
        final Path edge = this.folder.resolve(today.minusDays(7) + ".log");
        final Path broken = this.folder.resolve("2020-13-45.log");
        final Path other = this.folder.resolve("2020-01-01.txt");
        for (final Path file : List.of(old, edge, broken, other)) {
            Files.writeString(file, "x\n");
        }
        assertEquals(1, this.log.deleteOlderThan(7).join());
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(edge), "exactly keep-days old stays");
        assertTrue(Files.exists(broken));
        assertTrue(Files.exists(other));
    }
}
