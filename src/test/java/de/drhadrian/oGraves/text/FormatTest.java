package de.drhadrian.oGraves.text;

import de.drhadrian.oGraves.support.PluginTestBase;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.World;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Value formatting for English and German clients (the format.* keys come from the plugin's lang files). */
class FormatTest extends PluginTestBase {

    private final Format format = new Format("ograves", ZoneOffset.UTC, "world");

    private static String en(final Component component) {
        return render(component, Locale.ENGLISH);
    }

    private static String de(final Component component) {
        return render(component, Locale.GERMAN);
    }

    /** Some JDK locales use (narrow) no-break spaces; compare with plain spaces. */
    private static String render(final Component component, final Locale locale) {
        return PlainTextComponentSerializer.plainText().serialize(GlobalTranslator.render(component, locale))
            .replace(' ', ' ').replace(' ', ' ');
    }

    @Test
    void integers() {
        assertEquals("1,234", en(this.format.integer(1234, Locale.ENGLISH)));
        assertEquals("1.234", de(this.format.integer(1234, Locale.GERMAN)));
        assertEquals("-5", en(this.format.integer(-5, Locale.ENGLISH)));
    }

    @Test
    void decimalsHaveAtMostTwoDigits() {
        assertEquals("1,234.5", en(this.format.decimal(1234.5, Locale.ENGLISH)));
        assertEquals("1.234,5", de(this.format.decimal(1234.5, Locale.GERMAN)));
        assertEquals("1.23", en(this.format.decimal(1.23456, Locale.ENGLISH)));
        assertEquals("2", en(this.format.decimal(2.0, Locale.ENGLISH)));
    }

    @Test
    void percent() {
        assertEquals("45%", en(this.format.percent(0.45, Locale.ENGLISH)));
        assertEquals("45 %", de(this.format.percent(0.45, Locale.GERMAN)));
    }

    @Test
    void durationsShowTheTwoLargestNonZeroUnits() {
        final Duration twoHoursFive = Duration.ofHours(2).plusMinutes(5).plusSeconds(30);
        assertEquals("2h 5m", en(this.format.duration(twoHoursFive, Locale.ENGLISH)));
        assertEquals("2 Std. 5 Min.", de(this.format.duration(twoHoursFive, Locale.GERMAN)));
        assertEquals("1d 5m", en(this.format.duration(Duration.ofDays(1).plusMinutes(5).plusSeconds(3), Locale.ENGLISH)));
        assertEquals("45s", en(this.format.duration(Duration.ofSeconds(45), Locale.ENGLISH)));
        assertEquals("0s", en(this.format.duration(Duration.ofMillis(500), Locale.ENGLISH)));
        assertEquals("0 Sek.", de(this.format.duration(Duration.ZERO, Locale.GERMAN)));
        assertEquals("0s", en(this.format.duration(Duration.ofSeconds(-10), Locale.ENGLISH)));
        assertEquals("1,200d", en(this.format.duration(Duration.ofDays(1200), Locale.ENGLISH)));
    }

    @Test
    void dates() {
        final Instant instant = Instant.parse("2026-10-21T12:00:00Z");
        assertEquals("Oct 21, 2026", en(this.format.date(instant, Locale.ENGLISH)));
        assertEquals("21.10.2026", de(this.format.date(instant, Locale.GERMAN)));
        assertEquals("21.10.2026, 12:00", de(this.format.dateTime(instant, Locale.GERMAN)));
    }

    @Test
    void itemAmounts() {
        assertEquals("16x Oak Log", en(this.format.itemAmount(16, Component.text("Oak Log"), Locale.ENGLISH)));
        assertEquals("1.000x Eichenstamm", de(this.format.itemAmount(1000, Component.text("Eichenstamm"), Locale.GERMAN)));
    }

    @Test
    void coordinatesAreNotGrouped() {
        assertEquals("1234, 64, -30", en(this.format.coordinates(1234, 64, -30)));
        assertEquals("1234, 64, -30", de(this.format.coordinates(1234, 64, -30)));
    }

    @Test
    void mainWorldsGetTranslatedNames() {
        assertEquals("Overworld", en(this.format.world("world", World.Environment.NORMAL)));
        assertEquals("Overworld", de(this.format.world("world", World.Environment.NORMAL)), "dimension names stay English, also for German players");
        assertEquals("Nether", de(this.format.world("world_nether", World.Environment.NETHER)));
        assertEquals("The End", de(this.format.world("world_the_end", World.Environment.THE_END)));
        assertEquals("farmwelt", de(this.format.world("farmwelt", World.Environment.NORMAL)));
        assertEquals("event_nether", en(this.format.world("event_nether", World.Environment.NETHER)));
    }
}
