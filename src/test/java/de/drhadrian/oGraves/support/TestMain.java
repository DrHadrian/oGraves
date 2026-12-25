package de.drhadrian.oGraves.support;

import de.drhadrian.oGraves.Main;
import de.drhadrian.oGraves.config.PluginConfig;
import de.drhadrian.oGraves.display.DisplayManager;
import de.drhadrian.oGraves.grave.Grave;
import de.drhadrian.oGraves.log.BlockLogs;
import de.drhadrian.oGraves.text.ItemNames;
import de.drhadrian.oGraves.text.Texts;
import net.kyori.adventure.text.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The real plugin with two test replacements for things MockBukkit can't simulate:
 * item names ({@code ItemStack#effectiveName()}) and display entities.
 */
public class TestMain extends Main {

    /** Graves whose floating text would be shown, for assertions. */
    public final Set<UUID> shownTexts = ConcurrentHashMap.newKeySet();
    /** Makes removing every display throw, like Folia does for entities on its shutdown thread. */
    public volatile boolean failHideAll;
    /** Runs inside hideAll (once a reload swaps the graves in, that is inside {@code GraveService.apply}). */
    public volatile Runnable onHideAll = () -> { };
    /** {@code logging.coreprotect} at each CoreProtect lookup (startup, reload), and what was found. */
    public final List<Boolean> blockLogRequests = new ArrayList<>();
    public final List<BlockLogs.Resolved> blockLogResults = new ArrayList<>();

    @Override
    protected BlockLogs.Resolved resolveBlockLog(final boolean enabled) {
        this.blockLogRequests.add(enabled);
        final BlockLogs.Resolved resolved = super.resolveBlockLog(enabled);
        this.blockLogResults.add(resolved);
        return resolved;
    }

    @Override
    protected ItemNames itemNames() {
        return stack -> Component.text(stack.getType().getKey().getKey());
    }

    @Override
    protected DisplayManager createDisplays(final Texts texts, final PluginConfig config) {
        return new DisplayManager(this, this.threads(), texts, config) {
            @Override
            public void show(final Grave grave) {
                if (grave.placed() && grave.isActive()) {
                    TestMain.this.shownTexts.add(grave.id());
                } else {
                    TestMain.this.shownTexts.remove(grave.id());
                }
            }

            @Override
            public void hide(final UUID graveId) {
                TestMain.this.shownTexts.remove(graveId);
            }

            @Override
            public void hideAll() {
                if (TestMain.this.failHideAll) {
                    throw new NullPointerException("simulated: Folia can't remove entities while it shuts down");
                }
                TestMain.this.shownTexts.clear();
                TestMain.this.onHideAll.run();
            }

            @Override
            public Set<UUID> shownIds() {
                return Set.copyOf(TestMain.this.shownTexts);
            }
        };
    }
}
