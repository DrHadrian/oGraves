package de.drhadrian.oGraves.support;

import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * An SLF4J logger for tests that records every info, warn and error call. Only the plain
 * {@code level(String)} and {@code level(String, Throwable)} forms are used by the plugin; other
 * forms are recorded with their raw message.
 */
public final class RecordingLogger {

    public enum Level { TRACE, DEBUG, INFO, WARN, ERROR }

    public record Entry(Level level, String message, Throwable error) {
    }

    private static final Set<String> LEVELS = Set.of("trace", "debug", "info", "warn", "error");

    private final List<Entry> entries = Collections.synchronizedList(new ArrayList<>());
    private final Logger logger;

    public RecordingLogger() {
        this.logger = (Logger) Proxy.newProxyInstance(Logger.class.getClassLoader(), new Class<?>[]{Logger.class},
            (proxy, method, args) -> this.handle(proxy, method, args));
    }

    public Logger logger() {
        return this.logger;
    }

    public List<Entry> entries() {
        synchronized (this.entries) {
            return List.copyOf(this.entries);
        }
    }

    public List<String> messages(final Level level) {
        return this.entries().stream().filter(e -> e.level() == level).map(Entry::message).toList();
    }

    public void clear() {
        this.entries.clear();
    }

    private Object handle(final Object proxy, final Method method, final Object[] args) throws Throwable {
        final String name = method.getName();
        if (LEVELS.contains(name) && args != null && args.length > 0 && args[0] instanceof final String message) {
            Throwable error = null;
            if (args.length > 1 && args[args.length - 1] instanceof final Throwable t) {
                error = t;
            }
            this.entries.add(new Entry(Level.valueOf(name.toUpperCase(java.util.Locale.ROOT)), message, error));
            return null;
        }
        if (name.startsWith("is") && name.endsWith("Enabled")) {
            return true;
        }
        return switch (name) {
            case "getName" -> "test";
            case "toString" -> "RecordingLogger";
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            default -> {
                if (method.isDefault()) {
                    yield java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                }
                yield null;
            }
        };
    }
}
