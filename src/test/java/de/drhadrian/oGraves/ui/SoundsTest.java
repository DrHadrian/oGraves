package de.drhadrian.oGraves.ui;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Standard test: every Sounds constant is a valid, quiet, player-only UI sound. */
class SoundsTest {

    @Test
    void everyConstantIsListedAndValid() throws IllegalAccessException {
        int constants = 0;
        for (final Field field : Sounds.class.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) || field.getType() != Sound.class) {
                continue;
            }
            constants++;
            final Sound sound = (Sound) field.get(null);
            assertTrue(Sounds.ALL.contains(sound), field.getName() + " missing from ALL");
            assertEquals(Key.MINECRAFT_NAMESPACE, sound.name().namespace(), field.getName());
            assertTrue(sound.name().value().matches("[a-z0-9_]+(\\.[a-z0-9_]+)+"), field.getName() + ": " + sound.name());
            assertEquals(Sound.Source.MASTER, sound.source(), field.getName());
            assertTrue(sound.volume() > 0 && sound.volume() <= 0.5f, field.getName() + " volume");
            assertTrue(sound.pitch() >= 0.5f && sound.pitch() <= 2f, field.getName() + " pitch");
        }
        assertEquals(constants, Sounds.ALL.size());
    }
}
