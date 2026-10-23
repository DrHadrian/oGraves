package de.drhadrian.oGraves.text;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Standard test (guideline §13.1): the bundled lang files are complete, consistent and valid. */
class LangFilesTest {

    private static final List<String> FILES = List.of("lang/en.yml", "lang/de.yml");
    private static final Pattern TAG = Pattern.compile("(?<!\\\\)</?!?([a-z0-9_#-]+)(?::[^>]*)?>", Pattern.CASE_INSENSITIVE);
    private static final MiniMessage MM = MiniMessage.builder().tags(TagResolver.resolver(TagResolver.standard(), Palette.tags("Graves"))).build();
    /** Styling allowed in values: the palette, no italics (for item text), line breaks. Everything else is an argument. */
    private static final Set<String> STYLE_TAGS = Set.of("prefix", "primary", "separator", "hl", "success", "error", "warn", "muted",
        "i", "italic", "newline", "br");
    /** The only symbols the look-and-feel rules allow (besides letters, digits and punctuation). */
    private static final String ALLOWED_SYMBOLS = "»•–·…✔⚠✖";

    private static YamlConfiguration load(final String path) {
        try (InputStream in = LangFilesTest.class.getClassLoader().getResourceAsStream(path)) {
            final YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            return yaml;
        } catch (final Exception e) {
            throw new IllegalStateException(path, e);
        }
    }

    private static Set<String> keys(final YamlConfiguration yaml) {
        final Set<String> out = new TreeSet<>();
        for (final String key : yaml.getKeys(true)) {
            if (!yaml.isConfigurationSection(key)) {
                out.add(key);
            }
        }
        return out;
    }

    /** Tag names a value uses that MiniMessage doesn't know: the message's arguments. */
    private static Set<String> arguments(final String value) {
        final Set<String> out = new TreeSet<>();
        final Matcher m = TAG.matcher(value);
        while (m.find()) {
            final String tag = m.group(1).toLowerCase(Locale.ROOT);
            if (!MM.tags().has(tag)) {
                out.add(tag);
            }
        }
        return out;
    }

    @Test
    void allLanguagesHaveTheSameKeysAsEnglish() {
        final Set<String> english = keys(load("lang/en.yml"));
        for (final String file : FILES) {
            assertEquals(english, keys(load(file)), file + " has missing or extra keys");
        }
    }

    @Test
    void everyValueIsValidMiniMessageText() {
        for (final String file : FILES) {
            final YamlConfiguration yaml = load(file);
            for (final String key : keys(yaml)) {
                final Object value = yaml.get(key);
                assertInstanceOf(String.class, value, file + ": " + key + " must be text (the translation store only takes strings)");
                assertTrue(key.startsWith("ograves."), file + ": " + key + " is outside the ograves namespace");
                assertDoesNotThrow(() -> MM.deserialize((String) value), file + ": " + key);
            }
        }
    }

    @Test
    void germanUsesTheSameArgumentsAsEnglish() {
        final YamlConfiguration en = load("lang/en.yml");
        final YamlConfiguration de = load("lang/de.yml");
        for (final String key : keys(en)) {
            assertEquals(arguments(en.getString(key)), arguments(de.getString(key)), key);
        }
    }

    @Test
    void onlyPaletteColoursAndAllowedSymbols() {
        for (final String file : FILES) {
            final YamlConfiguration yaml = load(file);
            for (final String key : keys(yaml)) {
                final String value = yaml.getString(key);
                final Matcher m = TAG.matcher(value);
                while (m.find()) {
                    final String tag = m.group(1).toLowerCase(Locale.ROOT);
                    if (MM.tags().has(tag)) {
                        assertTrue(STYLE_TAGS.contains(tag), file + ": " + key + " uses <" + tag + ">, only palette tags are allowed");
                    }
                }
                value.codePoints().filter(c -> c >= 0x2000).forEach(c ->
                    assertTrue(ALLOWED_SYMBOLS.indexOf(c) >= 0, file + ": " + key + " uses the symbol " + Character.toString(c)));
                if (value.contains("<prefix>")) {
                    assertTrue(value.startsWith("<prefix>"), file + ": " + key + " must start with <prefix>");
                }
            }
        }
    }

    @Test
    void everyKeyUsedInCodeExists() throws IOException {
        final Set<String> known = keys(load("lang/en.yml"));
        final Pattern literal = Pattern.compile("\"(ograves\\.[a-z0-9.-]+)\"");
        final Set<String> used = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            // Permissions.java holds permission nodes (ograves.admin.*), not lang keys.
            for (final Path file : files.filter(f -> f.toString().endsWith(".java") && !f.endsWith("Permissions.java")).toList()) {
                final Matcher m = literal.matcher(Files.readString(file));
                while (m.find()) {
                    used.add(m.group(1));
                }
            }
        }
        assertFalse(used.isEmpty());
        for (final String key : used) {
            if (key.endsWith(".") || key.endsWith("-")) {
                // a prefix completed at runtime, e.g. "ograves.description." + name
                assertTrue(known.stream().anyMatch(k -> k.startsWith(key)), "no key starts with " + key);
            } else if (key.chars().filter(c -> c == '.').count() >= 2) {
                assertTrue(known.contains(key), "missing in en.yml: " + key);
            }
        }
    }
}
