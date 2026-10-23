package de.drhadrian.oGraves.ui;

import de.drhadrian.oGraves.support.PluginTestBase;
import net.kyori.adventure.dialog.DialogLike;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Our dialogs are closed on death, world change, reload and shutdown, and forgotten on quit. */
class DialogLifecycleTest extends PluginTestBase {

    /** MockBukkit players ignore dialogs; this one counts them. */
    static final class DialogPlayer extends PlayerMock {
        int shown;
        int closed;

        DialogPlayer(final ServerMock server, final String name) {
            super(server, name, UUID.randomUUID());
        }

        @Override
        public void showDialog(final DialogLike dialog) {
            this.shown++;
        }

        @Override
        public void closeDialog() {
            this.closed++;
        }
    }

    private DialogPlayer player;

    private OpenDialogs open() {
        return field(this.plugin, "dialogs", GraveDialogs.class).open();
    }

    @BeforeEach
    void setUp() {
        this.player = new DialogPlayer(this.server, "Player");
        this.server.addPlayer(this.player);
        // MockBukkit can't build Paper dialogs, so the dialog is marked as shown directly.
        this.open().opened(this.player);
        assertTrue(this.open().isOpen(this.player.getUniqueId()));
    }

    @Test
    void closedOnWorldChange() {
        this.server.getPluginManager().callEvent(new PlayerChangedWorldEvent(this.player, this.world));
        assertEquals(1, this.player.closed);
        assertFalse(this.open().isOpen(this.player.getUniqueId()));
    }

    @Test
    void closedOnDeath() {
        this.player.setHealth(0);
        assertEquals(1, this.player.closed);
    }

    @Test
    void closedOnReload() {
        this.plugin.reload();
        assertEquals(1, this.player.closed);
    }

    @Test
    void closedWhenThePluginStops() {
        this.server.getPluginManager().disablePlugin(this.plugin);
        assertEquals(1, this.player.closed);
    }

    @Test
    void forgottenOnQuitWithoutSendingAnything() {
        this.server.getPluginManager().callEvent(new PlayerQuitEvent(this.player, net.kyori.adventure.text.Component.empty(),
            PlayerQuitEvent.QuitReason.DISCONNECTED));
        assertFalse(this.open().isOpen(this.player.getUniqueId()));
        assertEquals(0, this.player.closed);
    }

    @Test
    void answeredDialogsAreNotClosedAgain() {
        this.open().answered(this.player.getUniqueId());
        this.player.setHealth(0);
        assertEquals(0, this.player.closed);
    }

    @Test
    void dialogsOlderThanTheirLifetimeAreAssumedClosed() {
        final long[] now = {0};
        final OpenDialogs tracker = new OpenDialogs(() -> now[0]);
        tracker.opened(this.player);
        now[0] = OpenDialogs.LIFETIME_MILLIS + 1;
        tracker.closeFor(this.player);
        assertEquals(0, this.player.closed, "might be someone else's dialog by now");
    }

    @Test
    void errorsInButtonsAreReportedNotThrown() {
        final GraveDialogs dialogs = field(this.plugin, "dialogs", GraveDialogs.class);
        dialogs.runSafely(this.player, () -> {
            throw new IllegalStateException("broken");
        });
        final String message = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
            .serialize(net.kyori.adventure.translation.GlobalTranslator.render(this.player.nextComponentMessage(), java.util.Locale.ENGLISH));
        assertTrue(message.contains("Something went wrong"), message);
    }

    @Test
    void closingTwiceSendsOnlyOneClose() {
        this.open().closeFor(this.player);
        this.open().closeFor(this.player);
        assertEquals(1, this.player.closed);
    }
}
