package com.rishi.url_shortener.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for Base62 short code generation.
 * Tests edge cases and boundary conditions.
 */
class ShortCodeGeneratorTest {

    private final ShortCodeGenerator generator = new ShortCodeGenerator();

    @Test
    @DisplayName("encode(0) should return 'a' (first Base62 character)")
    void encode_zero_returnsFirstCharacter() {
        assertEquals("a", generator.encode(0));
    }

    @Test
    @DisplayName("encode(61) should return '9' (last Base62 character)")
    void encode_61_returnsLastCharacter() {
        assertEquals("9", generator.encode(61));
    }

    @Test
    @DisplayName("encode(62) should return 'ba' (first two-char code)")
    void encode_62_returnsTwoCharCode() {
        assertEquals("ba", generator.encode(62));
    }

    @Test
    @DisplayName("encode(100_000_000) should produce a 5+ character code")
    void encode_baseCounterStart_producesMinimumLengthCode() {
        String code = generator.encode(100_000_000);
        assertNotNull(code);
        assertTrue(code.length() >= 5, "Code should be at least 5 characters, got: " + code);
    }

    @Test
    @DisplayName("encode(100_000_000) should produce 'gVKJo' specifically")
    void encode_baseCounterStart_producesExpectedCode() {
        // This is the documented first code from the architecture decision
        assertEquals("gVKJo", generator.encode(100_000_000));
    }

    @Test
    @DisplayName("Consecutive IDs should produce unique codes")
    void encode_consecutiveIds_areUnique() {
        long baseId = 100_000_000;
        String code1 = generator.encode(baseId);
        String code2 = generator.encode(baseId + 1);
        String code3 = generator.encode(baseId + 2);

        assertNotEquals(code1, code2);
        assertNotEquals(code2, code3);
        assertNotEquals(code1, code3);
    }

    @Test
    @DisplayName("encode should only produce alphanumeric characters")
    void encode_producesOnlyAlphanumericCharacters() {
        for (long i = 100_000_000; i < 100_000_100; i++) {
            String code = generator.encode(i);
            assertTrue(code.matches("^[a-zA-Z0-9]+$"),
                    "Code should be alphanumeric, got: " + code);
        }
    }

    @Test
    @DisplayName("encode of a large number should still produce a valid code")
    void encode_largeNumber_producesValidCode() {
        String code = generator.encode(Long.MAX_VALUE / 2);
        assertNotNull(code);
        assertTrue(code.length() >= 5);
        assertTrue(code.matches("^[a-zA-Z0-9]+$"));
    }
}
