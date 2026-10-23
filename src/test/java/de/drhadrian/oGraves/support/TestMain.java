package de.drhadrian.oGraves.support;

import de.drhadrian.oGraves.Main;
import de.drhadrian.oGraves.config.PluginConfig;
import de.drhadrian.oGraves.display.DisplayManager;
import de.drhadrian.oGraves.grave.Grave;
import de.drhadrian.oGraves.text.ItemNames;
import de.drhadrian.oGraves.text.Texts;
import net.kyori.adventure.text.Component;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * The real plugin with two test replacements for things MockBukkit can't simulate:
 * item names ({@code ItemStack#effectiveName()}) and display entities.
 */
public class TestMain extends Main {

    /** Graves whose floating text would be shown, for assertions. */
    public final Set<UUID> shownTexts = new HashSet<>();

    @Override
    protected ItemNames itemNames() {
        return stack -> Component.text(stack.getType().getKey().getKey());
    }

    @Override
    protected DisplayManager createDisplays(final Texts texts, final PluginConfig config) {
        return new DisplayManager(this, texts, config) {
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
                TestMain.this.shownTexts.clear();
            }

            @Override
            public Set<UUID> shownIds() {
                return Set.copyOf(TestMain.this.shownTexts);
            }
        };
    }
}
