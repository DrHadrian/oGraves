package de.drhadrian.oGraves.log;

import de.drhadrian.oGraves.command.Permissions;
import de.drhadrian.oGraves.grave.Grave;
import de.drhadrian.oGraves.support.PluginTestBase;
import de.drhadrian.oGraves.support.RecordingLogger;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.BlockState;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CoreProtect is optional: without it oGraves picks {@link BlockLog#NONE} and works as before. With a
 * block logger, tombstones are logged as built by the player who died and taken away by whoever
 * emptied, restored or removed them ({@code #oGraves} when they expired or the console did it), and
 * looting as a click on the grave by the looter. Refused actions log nothing.
 */
class BlockLogTest extends PluginTestBase {

    /** One call to the block logger. */
    record Call(String kind, String actor, int x, int y, int z, Material type) {
    }

    /** Records calls like CoreProtect would get them. */
    static final class RecordingBlockLog implements BlockLog {

        final List<Call> calls = new ArrayList<>();

        @Override
        public void removed(final String actor, final BlockState before) {
            this.calls.add(new Call("removed", actor, before.getX(), before.getY(), before.getZ(), before.getType()));
        }

        @Override
        public void placed(final String actor, final BlockState after) {
            this.calls.add(new Call("placed", actor, after.getX(), after.getY(), after.getZ(), after.getType()));
        }

        @Override
        public void interaction(final String actor, final Location location) {
            this.calls.add(new Call("interaction", actor, location.getBlockX(), location.getBlockY(), location.getBlockZ(),
                location.getBlock().getType()));
        }
    }

    private PlayerMock owner;
    private RecordingBlockLog recording;

    @BeforeEach
    void setUpOwner() {
        this.world.loadChunk(0, 0);
        this.owner = this.server.addPlayer("Owner");
        this.owner.addAttachment(this.plugin, Permissions.LOOT, true);
        this.owner.teleport(new Location(this.world, 0.5, 5, 0.5));
        this.recording = new RecordingBlockLog();
        this.service().blockLog(this.recording);
    }

    private Grave die() {
        this.server.getPluginManager().callEvent(new PlayerDeathEvent(this.owner, DamageSource.builder(DamageType.GENERIC).build(),
            new ArrayList<>(List.of(new ItemStack(Material.DIAMOND, 3))), 7, Component.text("died"), true));
        return this.service().registry().all().iterator().next();
    }

    @Test
    void withoutCoreProtectNothingIsLoggedAndGravesWorkAsBefore() {
        assertEquals(List.of(true), this.plugin.blockLogRequests, "looked for CoreProtect on startup");
        assertEquals(BlockLogs.State.MISSING, this.plugin.blockLogResults.getFirst().state());
        assertSame(BlockLog.NONE, this.plugin.blockLogResults.getFirst().log());
    }

    @Test
    void turnedOffInTheConfigCoreProtectIsNotUsed() {
        this.plugin.getConfig().set("logging.coreprotect", false);
        this.plugin.saveConfig();
        this.plugin.reload();
        assertEquals(List.of(true, false), this.plugin.blockLogRequests);
        assertEquals(BlockLogs.State.OFF, this.plugin.blockLogResults.getLast().state());
        assertSame(BlockLog.NONE, this.service().blockLog());
        final RecordingLogger log = new RecordingLogger();
        assertSame(BlockLog.NONE, BlockLogs.resolve(this.server, false, log.logger()).log());
    }

    @Test
    void onlyCoreProtectLogUsesCoreProtectsClasses() throws IOException {
        final List<String> users = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (final Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                if (Files.readString(file).contains("net.coreprotect")) {
                    users.add(file.getFileName().toString());
                }
            }
        }
        assertEquals(List.of("CoreProtectLog.java"), users.stream().filter(n -> !n.equals("BlockLogs.java")).toList(),
            "BlockLogs only names the main class as a string");
    }

    @Test
    void aTombstoneIsLoggedAsPlacedByThePlayerWhoDied() {
        die();
        assertEquals(List.of(
            new Call("placed", "Owner", 0, 5, 0, Material.BARRIER),
            new Call("placed", "Owner", 0, 6, 0, Material.PLAYER_HEAD)), this.recording.calls, "air is never logged as removed");
    }

    @Test
    void replacedBlocksAreLoggedAsRemovedFirst() {
        this.world.getBlockAt(0, 5, 0).setType(Material.SHORT_GRASS);
        die();
        assertEquals(new Call("removed", "Owner", 0, 5, 0, Material.SHORT_GRASS), this.recording.calls.getFirst());
        assertEquals(new Call("placed", "Owner", 0, 5, 0, Material.BARRIER), this.recording.calls.get(1));
    }

    @Test
    void lootingIsAClickByTheLooterAndEmptyingRemovesTheTombstoneAsThem() {
        final Grave grave = die();
        this.recording.calls.clear();
        this.service().quickLoot(this.owner, grave);
        assertEquals(new Call("interaction", "Owner", 0, 6, 0, Material.PLAYER_HEAD), this.recording.calls.getFirst(),
            "logged while the head is still there");
        assertTrue(this.recording.calls.contains(new Call("removed", "Owner", 0, 6, 0, Material.PLAYER_HEAD)), this.recording.calls.toString());
        assertTrue(this.recording.calls.contains(new Call("removed", "Owner", 0, 5, 0, Material.BARRIER)), this.recording.calls.toString());
    }

    @Test
    void aFriendLootingIsLoggedAsTheFriend() {
        final Grave grave = die();
        final PlayerMock friend = this.server.addPlayer("Friend");
        friend.addAttachment(this.plugin, Permissions.LOOT, true);
        this.owner.addAttachment(this.plugin, Permissions.TRUST, true);
        this.service().trust(this.owner, grave, friend.getUniqueId(), friend.getName());
        this.recording.calls.clear();
        this.service().quickLoot(friend, grave);
        assertEquals("Friend", this.recording.calls.getFirst().actor());
        assertTrue(this.recording.calls.stream().allMatch(c -> c.actor().equals("Friend")), this.recording.calls.toString());
    }

    @Test
    void aRefusedLootLogsNothing() {
        final Grave grave = die();
        this.recording.calls.clear();
        final PlayerMock stranger = this.server.addPlayer("Stranger");
        stranger.addAttachment(this.plugin, Permissions.LOOT, true);
        this.service().quickLoot(stranger, grave);
        assertEquals(List.of(), this.recording.calls);
    }

    @Test
    void anExpiredGraveIsTakenAwayByOGraves() {
        final Grave grave = die();
        this.recording.calls.clear();
        grave.expiresAt(System.currentTimeMillis() - 1);
        this.service().tick();
        assertEquals(List.of(
            new Call("removed", "#oGraves", 0, 6, 0, Material.PLAYER_HEAD),
            new Call("removed", "#oGraves", 0, 5, 0, Material.BARRIER)), this.recording.calls);
    }

    @Test
    void staffRemovingIsLoggedAsTheStaffMemberAndTheConsoleAsOGraves() {
        final Grave grave = die();
        final PlayerMock staff = this.server.addPlayer("Staff");
        staff.addAttachment(this.plugin, Permissions.REMOVE, true);
        this.recording.calls.clear();
        this.service().remove(staff, grave);
        assertTrue(this.recording.calls.stream().allMatch(c -> c.actor().equals("Staff")) && this.recording.calls.size() == 2,
            this.recording.calls.toString());

        this.owner.teleport(new Location(this.world, 4.5, 5, 0.5));
        final Grave second = die();
        this.recording.calls.clear();
        this.service().removeAll(this.server.getConsoleSender(), List.of(second), Permissions.PURGE, "purge");
        assertTrue(this.recording.calls.stream().allMatch(c -> c.actor().equals("#oGraves")) && this.recording.calls.size() == 2,
            this.recording.calls.toString());
    }
}
