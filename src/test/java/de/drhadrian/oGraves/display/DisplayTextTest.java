package de.drhadrian.oGraves.display;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.translation.Argument;
import org.bukkit.entity.TextDisplay;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DisplayTextTest {

    @Test
    void anEmptyTextGoesFirstSoTheServerAlwaysSendsTheNewOne() {
        final List<Component> set = new ArrayList<>();
        final TextDisplay display = (TextDisplay) Proxy.newProxyInstance(TextDisplay.class.getClassLoader(),
            new Class<?>[] {TextDisplay.class}, (proxy, method, args) -> {
                if (method.getName().equals("text") && args != null && args.length == 1) {
                    set.add((Component) args[0]);
                    return null;
                }
                throw new UnsupportedOperationException(method.getName());
            });
        final Component text = Component.translatable("test.owner", Argument.string("owner", "Alex"));

        DisplayText.set(display, text);

        assertEquals(List.of(Component.empty(), text), set);
    }

    @Test
    void argumentsAreVirtualComponentsWithAnEmptyFallback() {
        // Why DisplayText exists: unrendered, both owners are the same empty text.
        final Component alex = Argument.string("owner", "Alex").asComponent();
        final Component sam = Argument.string("owner", "Sam").asComponent();
        assertEquals("", ((net.kyori.adventure.text.TextComponent) alex).content());
        assertEquals("", ((net.kyori.adventure.text.TextComponent) sam).content());
    }
}
