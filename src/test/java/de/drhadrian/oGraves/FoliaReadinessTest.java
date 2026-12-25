package de.drhadrian.oGraves;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Folia (regionised threads) has no classic Bukkit scheduler, and a player may only be touched on
 * their own region's thread. These checks read the sources so a classic-scheduler call, or a player
 * action that doesn't go through {@link Threads}, can't slip back in.
 */
class FoliaReadinessTest {

    private static final Path SOURCES = Path.of("src/main/java");
    /** The classic scheduler: throws on Folia. */
    private static final Pattern CLASSIC = Pattern.compile("Bukkit\\.getScheduler\\(\\)|getServer\\(\\)\\.getScheduler\\(\\)|BukkitRunnable|BukkitTask|"
        + "runTaskTimer|runTaskLater|runTaskAsynchronously|\\.runTask\\(|callSyncMethod|isPrimaryThread");
    /** Folia only supports teleportAsync: Entity#teleport throws there. */
    private static final Pattern SYNC_TELEPORT = Pattern.compile("\\.teleport\\(");
    /** Player actions that must run on the player's own thread. */
    private static final Pattern PLAYER_ACTION = Pattern.compile("\\.(openInventory|closeInventory|showDialog|closeDialog|playSound)\\(");

    private static List<Path> sources() throws IOException {
        try (Stream<Path> files = Files.walk(SOURCES)) {
            return files.filter(f -> f.toString().endsWith(".java")).toList();
        }
    }

    @Test
    void theClassicSchedulerIsNeverUsed() throws IOException {
        final List<String> found = new ArrayList<>();
        for (final Path file : sources()) {
            final List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                final String line = lines.get(i).trim();
                if (!line.startsWith("*") && !line.startsWith("//") && CLASSIC.matcher(line).find()) {
                    found.add(file + ":" + (i + 1) + ": " + line);
                }
            }
        }
        assertEquals(List.of(), found, "use Threads (the region-aware schedulers) instead");
    }

    @Test
    void teleportsAreAsync() throws IOException {
        final List<String> found = new ArrayList<>();
        for (final Path file : sources()) {
            final List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                final String line = lines.get(i).trim();
                if (!line.startsWith("*") && !line.startsWith("//") && SYNC_TELEPORT.matcher(line).find()) {
                    found.add(file + ":" + (i + 1) + ": " + line);
                }
            }
        }
        assertEquals(List.of(), found, "use teleportAsync and continue in its future on the player's thread");
    }

    /**
     * A player action is only allowed inside a task handed to the player's thread
     * ({@code Threads.forPlayer}, {@code threads.onPlayer}) a few lines above.
     */
    @Test
    void playerActionsRunOnThePlayersThread() throws IOException {
        final List<String> found = new ArrayList<>();
        for (final Path file : sources()) {
            final List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                final String line = lines.get(i).trim();
                if (line.startsWith("*") || line.startsWith("//") || !PLAYER_ACTION.matcher(line).find()) {
                    continue;
                }
                boolean routed = false;
                for (int back = i; back >= Math.max(0, i - 12) && !routed; back--) {
                    final String before = lines.get(back);
                    routed = before.contains("Threads.forPlayer(") || before.contains("threads.onPlayer(") || before.contains("this.onPlayer(")
                        || before.contains("laterOnPlayer(");
                }
                if (!routed) {
                    found.add(file + ":" + (i + 1) + ": " + line);
                }
            }
        }
        assertEquals(List.of(), found, "touch players through Threads.forPlayer / threads.onPlayer");
    }

    @Test
    void theSourcesAreThere() throws IOException {
        assertTrue(sources().size() > 50, "the test reads the real sources (run from the project folder)");
    }
}
