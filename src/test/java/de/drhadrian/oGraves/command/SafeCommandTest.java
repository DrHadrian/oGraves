package de.drhadrian.oGraves.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** H2: unexpected exceptions in executors are handled, syntax errors still reach Brigadier. */
class SafeCommandTest {

    private final List<String> handled = new ArrayList<>();
    private final CommandDispatcher<String> dispatcher = new CommandDispatcher<>();

    private SafeCommand.ErrorHandler<String> handler() {
        return (source, input, error) -> this.handled.add(source + "|" + input + "|" + error.getMessage());
    }

    @Test
    void runtimeExceptionsAreHandledAndReturnZero() throws CommandSyntaxException {
        this.dispatcher.register(LiteralArgumentBuilder.<String>literal("boom")
            .executes(SafeCommand.wrap(ctx -> { throw new IllegalStateException("broken"); }, this.handler())));
        assertEquals(0, this.dispatcher.execute("boom", "Steve"));
        assertEquals(List.of("Steve|boom|broken"), this.handled);
    }

    @Test
    void normalResultsPassThrough() throws CommandSyntaxException {
        this.dispatcher.register(LiteralArgumentBuilder.<String>literal("ok")
            .executes(SafeCommand.wrap(ctx -> 7, this.handler())));
        assertEquals(7, this.dispatcher.execute("ok", "Steve"));
        assertTrue(this.handled.isEmpty());
    }

    @Test
    void syntaxErrorsAreNotSwallowed() {
        final SimpleCommandExceptionType type = new SimpleCommandExceptionType(new LiteralMessage("bad input"));
        this.dispatcher.register(LiteralArgumentBuilder.<String>literal("syntax")
            .executes(SafeCommand.wrap(ctx -> { throw type.create(); }, this.handler())));
        assertThrows(CommandSyntaxException.class, () -> this.dispatcher.execute("syntax", "Steve"));
        assertTrue(this.handled.isEmpty());
    }
}
