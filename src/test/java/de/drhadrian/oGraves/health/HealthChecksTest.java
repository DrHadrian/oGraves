package de.drhadrian.oGraves.health;

import de.drhadrian.oGraves.command.Permissions;
import de.drhadrian.oGraves.grave.CoreProtectHook;
import de.drhadrian.oGraves.grave.Grave;
import de.drhadrian.oGraves.grave.GraveService;
import de.drhadrian.oGraves.storage.StorageManager;
import de.drhadrian.oGraves.support.PluginTestBase;
import de.drhadrian.oGraves.support.RecordingLogger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The grave-specific health checks: loaded graves, integrity, integrations. Read-only. */
class HealthChecksTest extends PluginTestBase {

    private Grave grave;

    @BeforeEach
    void setUpGrave() {
        this.world.loadChunk(0, 0);
        final PlayerMock owner = this.server.addPlayer("Owner");
        owner.addAttachment(this.plugin, Permissions.LOOT, true);
        owner.teleport(new Location(this.world, 0.5, 5, 0.5));
        this.server.getPluginManager().callEvent(new PlayerDeathEvent(owner, DamageSource.builder(DamageType.GENERIC).build(),
            new ArrayList<>(List.of(new ItemStack(Material.DIAMOND))), 0, Component.text("died"), true));
        this.grave = this.service().registry().all().iterator().next();
    }

    private static String plain(final Component component) {
        return PlainTextComponentSerializer.plainText().serialize(GlobalTranslator.render(component, Locale.ENGLISH));
    }

    @Test
    void gravesCountsActiveAndExpired() {
        final GraveService service = this.service();
        final HealthCheck.Result fresh = new GravesCheck("ograves", service).run();
        assertEquals(HealthCheck.State.OK, fresh.state());
        assertEquals("1 active · 0 expired", plain(fresh.value()));
        this.grave.expiresAt(System.currentTimeMillis() - 1);
        service.tick();
        assertEquals("0 active · 1 expired", plain(new GravesCheck("ograves", service).run().value()));
    }

    @Test
    void gravesFailWhileTheStorageIsLocked() {
        field(this.plugin, "storage", StorageManager.class).lock("test");
        assertEquals(HealthCheck.State.FAIL, new GravesCheck("ograves", this.service()).run().state());
    }

    @Test
    void integrityReportsAChangedTombstone() {
        final IntegrityCheck check = new IntegrityCheck("ograves", this.service());
        assertEquals(HealthCheck.State.OK, check.run().state());
        this.world.getBlockAt(0, 6, 0).setType(Material.GLASS);
        this.service().onChunkReady(this.grave);
        final HealthCheck.Result result = check.run();
        assertEquals(HealthCheck.State.WARN, result.state());
        assertEquals("1 problem", plain(result.value()));
        assertTrue(plain(result.reason()).contains("1 with a missing or changed tombstone"), plain(result.reason()));
    }

    @Test
    void integrationsWithoutCoreProtectAreFine() {
        final CoreProtectHook hook = new CoreProtectHook(new RecordingLogger().logger());
        hook.connect(this.server.getPluginManager(), true);
        assertEquals(CoreProtectHook.State.ABSENT, hook.state());
        final HealthCheck.Result result = new IntegrationsCheck("ograves", hook).run();
        assertEquals(HealthCheck.State.OK, result.state());
        assertEquals("CoreProtect not installed", plain(result.value()));
    }

    @Test
    void checksNeverChangeAnything() {
        final int before = this.service().registry().all().size();
        new GravesCheck("ograves", this.service()).run();
        new IntegrityCheck("ograves", this.service()).run();
        assertEquals(before, this.service().registry().all().size());
        assertEquals(Material.PLAYER_HEAD, this.world.getBlockAt(0, 6, 0).getType());
    }
}
