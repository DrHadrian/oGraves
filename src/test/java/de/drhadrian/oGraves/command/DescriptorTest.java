package de.drhadrian.oGraves.command;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Standard test (guideline §13.1): Permissions and plugin.yml declare exactly the same nodes, all default false. */
class DescriptorTest {

    /** plugin.yml keys contain dots, so it is read with '/' as path separator. */
    private static YamlConfiguration pluginYml() {
        try (InputStream in = DescriptorTest.class.getClassLoader().getResourceAsStream("plugin.yml")) {
            assertNotNull(in);
            final YamlConfiguration yaml = new YamlConfiguration();
            yaml.options().pathSeparator('/');
            yaml.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            return yaml;
        } catch (final Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Set<String> constants() throws IllegalAccessException {
        final Set<String> out = new TreeSet<>();
        for (final Field field : Permissions.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
                out.add((String) field.get(null));
            }
        }
        return out;
    }

    private static ConfigurationSection permissions() {
        final ConfigurationSection perms = pluginYml().getConfigurationSection("permissions");
        assertNotNull(perms);
        return perms;
    }

    @Test
    void everyConstantIsDeclaredAndEveryDeclaredNodeIsAConstantOrWildcard() throws IllegalAccessException {
        final Set<String> declared = new TreeSet<>(permissions().getKeys(false));
        final Set<String> expected = new TreeSet<>(constants());
        expected.addAll(Set.of("ograves.command.*", "ograves.admin.*", "ograves.*"));
        assertEquals(expected, declared);
    }

    @Test
    void everythingDefaultsToFalseAndHasADescription() {
        final ConfigurationSection perms = permissions();
        for (final String node : perms.getKeys(false)) {
            assertEquals("false", String.valueOf(perms.get(node + "/default")).toLowerCase(), node + " must default to false");
            assertFalse(String.valueOf(perms.get(node + "/description", "")).isBlank(), node + " needs a description");
        }
    }

    @Test
    void wildcardsHoldExactlyTheirNodes() {
        final ConfigurationSection perms = permissions();
        for (final String scope : new String[]{"command", "admin"}) {
            final ConfigurationSection children = perms.getConfigurationSection("ograves." + scope + ".*/children");
            assertNotNull(children, scope);
            final Set<String> expected = new TreeSet<>();
            for (final String node : Permissions.ALL) {
                if (node.startsWith("ograves." + scope + ".")) {
                    expected.add(node);
                }
            }
            assertEquals(expected, new TreeSet<>(children.getKeys(false)), "ograves." + scope + ".*");
        }
        final ConfigurationSection all = perms.getConfigurationSection("ograves.*/children");
        assertNotNull(all);
        assertEquals(Set.of("ograves.command.*", "ograves.admin.*"), all.getKeys(false));
    }

    @Test
    void allListsEveryConcreteNodeAndFollowsTheScheme() throws IllegalAccessException {
        assertEquals(constants(), new TreeSet<>(Permissions.ALL));
        assertEquals(Permissions.ALL.size(), new TreeSet<>(Permissions.ALL).size(), "no duplicates");
        for (final String node : Permissions.ALL) {
            assertTrue(node.matches("ograves\\.(command|admin)\\.[a-z-]+"), node);
        }
    }

    @Test
    void noCommandsSectionInPluginYml() {
        assertFalse(pluginYml().contains("commands"), "commands are registered with Brigadier");
    }

    @Test
    void coreProtectIsOnlyASoftDependency() {
        final YamlConfiguration yaml = pluginYml();
        assertEquals(java.util.List.of("CoreProtect"), yaml.getStringList("softdepend"));
        assertFalse(yaml.contains("depend"), "no hard dependencies");
    }

    @Test
    void declaresFoliaSupport() {
        assertTrue(pluginYml().getBoolean("folia-supported"), "oGraves runs on Folia");
    }
}
