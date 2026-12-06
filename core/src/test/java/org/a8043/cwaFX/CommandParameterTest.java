package org.a8043.cwaFX;

import org.a8043.cwaFX.commands.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.a8043.cwaFX.commands.CommandParameter.Type.*;

class CommandParameterTest {
    @Test void normalizesExactIntegersWithoutLosingPrecision() {
        var integer = CommandParameter.required("count", "Count", INTEGER);
        assertEquals(Long.MAX_VALUE, integer.normalize(BigInteger.valueOf(Long.MAX_VALUE)));
        assertEquals(Long.MIN_VALUE, integer.parse(Long.toString(Long.MIN_VALUE)));
        assertEquals(3L, integer.normalize(new BigDecimal("3.0")));
        assertThrows(IllegalArgumentException.class, () -> integer.normalize(3.1));
        assertThrows(IllegalArgumentException.class, () -> integer.normalize(BigInteger.ONE.shiftLeft(64)));
        assertThrows(IllegalArgumentException.class, () -> integer.normalize("3"));
    }

    @Test void validatesBooleansNumbersAndEnumsWithoutImplicitConversions() {
        var number = CommandParameter.required("number", "Number", NUMBER);
        assertEquals(1.5, number.parse("1.5"));
        assertThrows(IllegalArgumentException.class, () -> number.normalize(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> number.parse("Infinity"));
        var bool = CommandParameter.required("flag", "Flag", BOOLEAN);
        assertEquals(false, bool.normalize(false));
        assertThrows(IllegalArgumentException.class, () -> bool.normalize("false"));
        assertThrows(IllegalArgumentException.class, () -> bool.parse("anything"));
        var choice = new CommandParameter("mode", "Mode", ENUM, true, "fast", List.of("fast", "slow"));
        assertEquals("slow", choice.normalize("slow"));
        assertThrows(IllegalArgumentException.class, () -> choice.normalize("FAST"));
    }

    @Test void validatesSchemaAndRequiredTextAtConstructionAndInvocation() {
        assertThrows(IllegalArgumentException.class, () -> CommandParameter.required(" ", "Name", STRING));
        assertThrows(IllegalArgumentException.class,
            () -> new CommandParameter("mode", "Mode", ENUM, false, null, List.of("a", "a")));
        assertThrows(IllegalArgumentException.class,
            () -> CommandParameter.optional("count", "Count", INTEGER, "wrong"));
        var text = CommandParameter.required("text", "Text", STRING);
        assertEquals("command.validation.required", assertThrows(IllegalArgumentException.class,
            () -> text.parse(" ")).getMessage());
        assertThrows(IllegalArgumentException.class, () -> text.normalize(null));
        assertNull(CommandParameter.optional("text", "Text", STRING, null).normalize(null));
        var parameter = CommandParameter.required("same", "Name", STRING);
        assertThrows(IllegalArgumentException.class, () -> CommandDefinition.builder("test", "Test")
            .parameters(parameter, parameter).handler((context, arguments) -> null));
        assertThrows(IllegalArgumentException.class,
            () -> CommandDefinition.builder("", "Test").handler((context, arguments) -> null));
    }
}
