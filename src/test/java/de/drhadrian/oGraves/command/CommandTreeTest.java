package de.drhadrian.oGraves.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.CommandNode;
import de.drhadrian.oGraves.grave.Grave;
import de.drhadrian.oGraves.support.PluginTestBase;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Locale;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The real /grave tree in a Brigadier dispatcher: visibility, parsing, suggestions and execution. */
class CommandTreeTest extends PluginTestBase {

    /**
     * A command source like the server's: who sent it and as whom it runs. Built as a proxy so it
     * keeps compiling when Paper adds methods to the interface; default methods run as declared.
     */
    private static CommandSourceStack source(final CommandSender sender, final @Nullable Entity executor, final Location location) {
        return (CommandSourceStack) java.lang.reflect.Proxy.newProxyInstance(CommandSourceStack.class.getClassLoader(),
            new Class<?>[]{CommandSourceStack.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getSender" -> sender;
                case "getExecutor" -> executor;
                case "getLocation" -> location;
                case "withLocation" -> source(sender, executor, (Location) args[0]);
                case "withExecutor" -> source(sender, (Entity) args[0], location);
                case "toString" -> "Source[" + sender.getName() + " as " + (executor == null ? "-" : executor.getName()) + "]";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> {
                    if (method.isDefault()) {
                        yield java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    throw new UnsupportedOperationException(method.getName());
                }
            });
    }

    private CommandDispatcher<CommandSourceStack> dispatcher;
    private PlayerMock owner;
    private PlayerMock guest;
    private Grave grave;

    @BeforeEach
    void setUpTree() {
        this.dispatcher = new CommandDispatcher<>();
        this.dispatcher.getRoot().addChild(field(this.plugin, "command", GraveCommand.class).build());
        this.world.loadChunk(0, 0);
        this.owner = this.server.addPlayer("Owner");
        this.guest = this.server.addPlayer("Guest");
        this.owner.addAttachment(this.plugin, Permissions.LOOT, true);
        this.owner.teleport(new Location(this.world, 0.5, 5, 0.5));
        final List<ItemStack> drops = new ArrayList<>(List.of(new ItemStack(Material.DIAMOND, 3), new ItemStack(Material.BREAD, 5)));
        this.server.getPluginManager().callEvent(new PlayerDeathEvent(this.owner, DamageSource.builder(DamageType.GENERIC).build(), drops, 4,
            Component.text("died"), true));
        this.grave = this.service().registry().all().iterator().next();
    }

    private CommandSourceStack as(final PlayerMock player) {
        return source(player, player, player.getLocation());
    }

    private CommandSourceStack console() {
        return source(this.server.getConsoleSender(), null, new Location(this.world, 0, 64, 0));
    }

    private void grant(final PlayerMock player, final String... permissions) {
        for (final String permission : permissions) {
            player.addAttachment(this.plugin, permission, true);
        }
    }

    private int run(final String command, final CommandSourceStack source) throws CommandSyntaxException {
        return this.dispatcher.execute(command, source);
    }

    private static String plain(final Component component) {
        return PlainTextComponentSerializer.plainText().serialize(GlobalTranslator.render(component, Locale.ENGLISH));
    }

    private static List<String> messages(final PlayerMock player) {
        final List<String> out = new ArrayList<>();
        Component next;
        while ((next = player.nextComponentMessage()) != null) {
            out.add(plain(next));
        }
        return out;
    }

    /** The subcommands this source can see (what the client's command tree and tab completion show). */
    private List<String> visible(final CommandSourceStack source, final String... path) {
        CommandNode<CommandSourceStack> node = this.dispatcher.getRoot().getChild("grave");
        if (!node.canUse(source)) {
            return List.of();
        }
        for (final String part : path) {
            node = node.getChild(part);
            if (node == null || !node.canUse(source)) {
                return List.of();
            }
        }
        return node.getChildren().stream().filter(child -> child.canUse(source)).map(CommandNode::getName).toList();
    }

    private List<String> suggestions(final String input, final CommandSourceStack source) {
        final ParseResults<CommandSourceStack> parse = this.dispatcher.parse(input, source);
        return this.dispatcher.getCompletionSuggestions(parse).join().getList().stream().map(Suggestion::getText).toList();
    }

    private String shortId() {
        return this.grave.id().toString().substring(0, 8);
    }

    // ------------------------------------------------------------------ visibility

    @Test
    void rootIsHiddenWithoutAnyPermission() {
        assertThrows(CommandSyntaxException.class, () -> this.run("grave", this.as(this.guest)));
        assertFalse(this.dispatcher.getRoot().getChild("grave").canUse(this.as(this.guest)));
        this.grant(this.guest, Permissions.LIST);
        assertTrue(this.dispatcher.getRoot().getChild("grave").canUse(this.as(this.guest)));
    }

    @Test
    void theLootPermissionAloneShowsTheRootButNoCommands() throws CommandSyntaxException {
        assertTrue(this.dispatcher.getRoot().getChild("grave").canUse(this.as(this.owner)), "loot is a plugin permission");
        assertEquals(List.of(), this.visible(this.as(this.owner)));
        this.run("grave", this.as(this.owner));
        assertEquals(List.of("Graves » You don't have permission to do that."), messages(this.owner));
    }

    @Test
    void helpListsOnlyAllowedCommands() throws CommandSyntaxException {
        this.grant(this.guest, Permissions.HELP, Permissions.LIST, Permissions.TRUST);
        this.run("grave", this.as(this.guest));
        final List<String> help = messages(this.guest);
        assertEquals("Graves » Commands", help.getFirst());
        assertTrue(help.contains("  • /grave list [page] – Shows your graves."), help.toString());
        assertTrue(help.contains("  • /grave trust [player] [grave] – Lets a player loot your grave."), help.toString());
        assertFalse(help.stream().anyMatch(l -> l.contains("/grave purge")), "only allowed commands are listed");
    }

    @Test
    void playersOnlySeeTheSubcommandsTheyMayUse() {
        this.grant(this.guest, Permissions.HELP, Permissions.LIST, Permissions.TRUST);
        final List<String> visible = this.visible(this.as(this.guest));
        assertTrue(visible.containsAll(List.of("help", "list", "trust", "untrust")), visible.toString());
        assertFalse(visible.contains("restore"));
        assertFalse(visible.contains("reload"));
        assertEquals(List.of("page"), this.visible(this.as(this.guest), "list"), "list player, near and expired are staff only");
    }

    @Test
    void consoleMayUseEverythingExceptPlayerOnlyNodes() {
        final List<String> visible = this.visible(this.console());
        assertTrue(visible.containsAll(List.of("reload", "purge", "storage", "inspect", "version", "restore", "log", "extend")),
            visible.toString());
        assertFalse(visible.contains("tp"), "tp needs a player to teleport");
        assertFalse(visible.contains("open"));
        assertFalse(visible.contains("trust"));
    }

    // ------------------------------------------------------------------ player commands

    @Test
    void ownListShowsActiveGravesWithTimeLeft() throws CommandSyntaxException {
        this.grant(this.owner, Permissions.LIST);
        this.run("grave list", this.as(this.owner));
        final List<String> lines = messages(this.owner);
        assertEquals("Graves » Your graves (page 1 of 1, 1 in total)", lines.getFirst());
        assertTrue(lines.get(1).contains("0, 5, 0 in Overworld · 8 items · "), lines.toString());
        assertTrue(lines.get(1).endsWith("left · shared with nobody"), lines.toString());
    }

    @Test
    void trustByNameAndGraveIdThenUntrust() throws CommandSyntaxException {
        this.grant(this.owner, Permissions.TRUST);
        assertEquals(List.of(this.shortId()), this.suggestions("grave trust Guest ", this.as(this.owner)));
        this.run("grave trust Guest " + this.shortId(), this.as(this.owner));
        assertTrue(this.grave.isTrusted(this.guest.getUniqueId()));
        assertTrue(this.suggestions("grave untrust ", this.as(this.owner)).contains("Guest"));
        this.run("grave untrust Guest", this.as(this.owner));
        assertFalse(this.grave.isTrusted(this.guest.getUniqueId()), "without a grave: removed from all your graves");
        final List<String> replies = messages(this.owner);
        assertTrue(replies.stream().anyMatch(m -> m.contains("Guest can now loot your grave")), replies.toString());
        assertTrue(replies.stream().anyMatch(m -> m.contains("Guest can no longer loot your grave")), replies.toString());
    }

    @Test
    void trustingSomeoneElsesGraveIsRefused() throws CommandSyntaxException {
        this.grant(this.guest, Permissions.TRUST);
        assertEquals(List.of(), this.suggestions("grave trust Owner ", this.as(this.guest)), "only your own graves are suggested");
        assertEquals(0, this.run("grave trust Owner " + this.shortId(), this.as(this.guest)));
        assertTrue(this.grave.trusted().isEmpty());
    }

    @Test
    void executeAsUsesTheExecutorNotTheSender() throws CommandSyntaxException {
        this.grant(this.owner, Permissions.LIST);
        final CommandSourceStack source = source(this.server.getConsoleSender(), this.owner, this.owner.getLocation());
        assertEquals(1, this.run("grave list", source));
    }

    // ------------------------------------------------------------------ staff commands

    @Test
    void graveIdsAreParsedAndSuggested() throws CommandSyntaxException {
        this.grant(this.guest, Permissions.INSPECT);
        assertEquals(List.of(this.shortId()), this.suggestions("grave inspect ", this.as(this.guest)));
        this.run("grave inspect " + this.shortId(), this.as(this.guest));
        final List<String> lines = messages(this.guest);
        assertEquals("Graves » Grave " + this.grave.id(), lines.getFirst());
        assertTrue(lines.contains("  • Contents: 8 items · 4 xp"), lines.toString());
        assertThrows(CommandSyntaxException.class, () -> this.run("grave inspect zzzzzzzz", this.as(this.guest)));
        assertThrows(CommandSyntaxException.class, () -> this.run("grave inspect abc", this.as(this.guest)), "ids need 4+ characters");
    }

    @Test
    void ownerNamesIncludeOfflineGraveOwners() throws CommandSyntaxException {
        this.grant(this.guest, Permissions.LIST_OTHERS);
        this.owner.disconnect();
        assertTrue(this.suggestions("grave list player O", this.as(this.guest)).contains("Owner"));
        this.run("grave list player Owner", this.as(this.guest));
        assertTrue(messages(this.guest).getFirst().startsWith("Graves » Graves of Owner"));
        assertThrows(CommandSyntaxException.class, () -> this.run("grave list player Nobody123", this.as(this.guest)));
    }

    @Test
    void numbersAreBounded() {
        this.grant(this.guest, Permissions.LIST_OTHERS, Permissions.EXTEND);
        assertThrows(CommandSyntaxException.class, () -> this.run("grave list near 999", this.as(this.guest)));
        assertThrows(CommandSyntaxException.class, () -> this.run("grave list near 0", this.as(this.guest)));
        assertThrows(CommandSyntaxException.class, () -> this.run("grave extend " + this.shortId() + " 0", this.as(this.guest)));
        assertThrows(CommandSyntaxException.class, () -> this.run("grave extend " + this.shortId() + " 99999", this.as(this.guest)));
    }

    @Test
    void consoleConfirmsDestructiveCommandsByRepeatingThem() throws CommandSyntaxException {
        this.run("grave purge Owner", this.console());
        assertNotNull(this.service().registry().byId(this.grave.id()), "nothing happens before the confirmation");
        this.run("grave purge Owner confirm", this.console());
        assertNull(this.service().registry().byId(this.grave.id()));
        assertEquals(Material.AIR, this.world.getBlockAt(0, 6, 0).getType(), "tombstone removed");
    }

    @Test
    void removeByIdNeedsConfirmationToo() throws CommandSyntaxException {
        this.run("grave remove " + this.shortId(), this.console());
        assertNotNull(this.service().registry().byId(this.grave.id()));
        this.run("grave remove " + this.shortId() + " confirm", this.console());
        assertNull(this.service().registry().byId(this.grave.id()));
    }

    @Test
    void restoreNeedsAReceiverWhenTheOwnerIsOffline() throws CommandSyntaxException {
        this.owner.disconnect();
        assertEquals(0, this.run("grave restore " + this.shortId(), this.console()));
        assertNotNull(this.service().registry().byId(this.grave.id()));
        this.run("grave restore " + this.shortId() + " Guest", this.console());
        assertNull(this.service().registry().byId(this.grave.id()));
        assertEquals(3, this.guest.getInventory().all(Material.DIAMOND).values().stream().mapToInt(ItemStack::getAmount).sum());
    }

    @Test
    void lootLogShowsWhoTookWhat() throws Exception {
        this.service().quickLoot(this.owner, this.grave);
        this.grant(this.guest, Permissions.LOG);
        this.run("grave log Owner", this.as(this.guest));
        final List<String> lines = this.waitFor(this.chat(this.guest), "took back");
        assertTrue(lines.stream().anyMatch(l -> l.contains("Owner took back 8 items and 4 xp")), lines.toString());
    }

    @Test
    void expiredListAndExtend() throws CommandSyntaxException {
        this.grant(this.guest, Permissions.LIST_OTHERS, Permissions.EXTEND);
        this.run("grave extend " + this.shortId() + " 30", this.as(this.guest));
        final List<String> extended = messages(this.guest);
        assertTrue(extended.getFirst().contains("Owner's grave now lasts 3h"), extended.toString());
        this.grave.expiresAt(System.currentTimeMillis() - 1);
        this.service().tick();
        this.run("grave list expired", this.as(this.guest));
        final List<String> lines = messages(this.guest);
        assertTrue(lines.getFirst().startsWith("Graves » Expired graves"), lines.toString());
        assertTrue(lines.get(1).endsWith("expired"), lines.toString());
    }

    @Test
    void infoAndVersionReadThePluginMetadata() throws CommandSyntaxException {
        this.grant(this.guest, Permissions.INFO, Permissions.VERSION);
        this.run("grave info", this.as(this.guest));
        final List<String> info = messages(this.guest);
        assertEquals(3, info.size(), info.toString());
        assertTrue(info.getLast().startsWith("Version "), info.toString());
        this.run("grave version", this.as(this.guest));
        final String version = messages(this.guest).getFirst();
        final String expected = "Graves » " + this.plugin.getPluginMeta().getName() + " " + this.plugin.getPluginMeta().getVersion() + " on ";
        assertTrue(version.startsWith(expected), version + " should start with " + expected);
    }

    // ------------------------------------------------------------------ status and reload

    /** Ticks until a message containing {@code text} arrived (status, log and reload reply asynchronously). */
    private List<String> waitFor(final Supplier<String> next, final String text) throws InterruptedException {
        final List<String> seen = new ArrayList<>();
        final long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            this.server.getScheduler().performOneTick();
            String message;
            while ((message = next.get()) != null) {
                seen.add(message);
            }
            if (seen.stream().anyMatch(m -> m.contains(text))) {
                return seen;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("No message containing '" + text + "', got " + seen);
    }

    private Supplier<String> chat(final PlayerMock player) {
        return () -> {
            final Component next = player.nextComponentMessage();
            return next == null ? null : plain(next);
        };
    }

    @Test
    void statusShowsEveryCheck() throws Exception {
        this.grant(this.guest, Permissions.STATUS);
        this.run("grave status", this.as(this.guest));
        final List<String> lines = this.waitFor(this.chat(this.guest), "OK: ");
        assertEquals("Graves » Status", lines.getFirst());
        assertEquals(10, lines.size(), "header, 8 checks, summary: " + lines);
        assertTrue(lines.stream().anyMatch(l -> l.startsWith("  • Storage: SQLite · schema 2")), lines.toString());
        assertTrue(lines.contains("  • Graves loaded: 1 active · 0 expired ✔"), lines.toString());
        assertTrue(lines.contains("  • Logging: CoreProtect not installed · log files · grave history · kept forever ✔"), lines.toString());
        assertTrue(lines.contains("  • Grave integrity: No problems ✔"), lines.toString());
        assertTrue(lines.getLast().matches("OK: \\d+ · Warnings: \\d+ · Failed: 0 · \\d+ ms"), lines.getLast());
    }

    @Test
    void consoleGetsTheStatusAsPlainEnglishLines() throws Exception {
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) this.server.getConsoleSender();
        while (console.nextComponentMessage() != null) {
            // drop earlier output
        }
        this.run("grave status", this.console());
        final List<String> lines = this.waitFor(() -> {
            final Component next = console.nextComponentMessage();
            return next == null ? null : plain(next);
        }, "OK: ");
        assertEquals("Graves » Status", lines.getFirst());
        assertTrue(lines.stream().anyMatch(l -> l.startsWith("  • Language files: de, en")), lines.toString());
    }

    @Test
    void reloadRepliesOnceTheChecksRanAgain() throws Exception {
        this.grant(this.guest, Permissions.RELOAD);
        this.run("grave reload", this.as(this.guest));
        this.waitFor(this.chat(this.guest), "Configuration and language files reloaded.");

        this.plugin.getConfig().set("expiry.minutes", -5);
        this.plugin.saveConfig();
        this.run("grave reload", this.as(this.guest));
        this.waitFor(this.chat(this.guest), "Reloaded with 1 problems. Run /grave status for details.");
    }

    // ------------------------------------------------------------------ grave history

    @Test
    void historyIsOnlyThereWithItsPermission() {
        assertThrows(CommandSyntaxException.class, () -> this.run("grave history Owner", this.as(this.guest)));
    }

    @Test
    void historyListsOpenAndFinishedGravesNewestFirstWithARestoreButton() throws Exception {
        this.service().quickLoot(this.owner, this.grave); // finished: looted by the owner
        this.owner.teleport(new Location(this.world, 4.5, 5, 0.5));
        this.server.getPluginManager().callEvent(new PlayerDeathEvent(this.owner, DamageSource.builder(DamageType.GENERIC).build(),
            new ArrayList<>(List.of(new ItemStack(Material.EMERALD, 2))), 0, Component.text("died"), true));
        this.grant(this.guest, Permissions.HISTORY, Permissions.RESTORE);
        this.run("grave history Owner", this.as(this.guest));
        final List<String> lines = this.waitFor(this.chat(this.guest), "Grave history of Owner");
        final int header = lines.indexOf(lines.stream().filter(l -> l.contains("Grave history of Owner")).findFirst().orElseThrow());
        assertEquals("Graves » Grave history of Owner (page 1 of 1, 2 in total)", lines.get(header));
        final List<String> entries = lines.subList(header + 1, lines.size());
        assertTrue(entries.size() >= 2, lines.toString());
        assertTrue(entries.get(0).contains("4, 5, 0") && entries.get(0).contains("· 2 items · open [Restore]"), entries.get(0));
        assertTrue(entries.get(1).contains("0, 5, 0") && entries.get(1).contains("· 8 items · looted by Owner,"), "the items it held at death: "
            + entries.get(1));
        assertTrue(entries.get(1).endsWith("[Restore]"), entries.get(1));
    }

    @Test
    void restoringAFinishedGraveFromTheConsoleNeedsConfirmAndGivesTheSnapshot() throws Exception {
        this.service().quickLoot(this.owner, this.grave);
        this.owner.getInventory().clear();
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) this.server.getConsoleSender();
        while (console.nextComponentMessage() != null) {
            // drop earlier output
        }
        final java.util.function.Supplier<String> consoleChat = () -> {
            final Component next = console.nextComponentMessage();
            return next == null ? null : plain(next);
        };
        this.run("grave restore " + this.grave.id(), this.console());
        final List<String> asked = this.waitFor(consoleChat, "Repeat the command with confirm");
        assertTrue(asked.stream().anyMatch(l -> l.contains("This grave was already looted by Owner") && l.contains("8 items it held at death to Owner")),
            asked.toString());
        assertFalse(this.owner.getInventory().contains(Material.DIAMOND), "nothing given yet");

        this.run("grave restore " + this.grave.id() + " confirm", this.console());
        this.waitFor(consoleChat, "Gave the items from Owner's grave to Owner.");
        assertTrue(this.owner.getInventory().contains(Material.DIAMOND, 3));
        assertTrue(this.owner.getInventory().contains(Material.BREAD, 5));
        this.service().storage().backend().flush().join();
        assertEquals("restored", this.service().storage().graves().find(this.grave.id()).join().state());
    }

    @Test
    void anUnknownFullIdIsReportedWhenTheCommandRuns() throws Exception {
        this.grant(this.guest, Permissions.RESTORE);
        final UUID unknown = UUID.randomUUID();
        this.run("grave restore " + unknown, this.as(this.guest));
        this.waitFor(this.chat(this.guest), "No grave found for " + unknown);
        assertThrows(CommandSyntaxException.class, () -> this.run("grave restore abc", this.as(this.guest)), "short ids must be loaded graves");
    }
}
