package com.customdiscs;

import com.customdiscs.util.ArgTokenizer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ArgTokenizerTest {
    @Test void quotedName() {
        var r = ArgTokenizer.tokenize("get \"Ocean Drive\" Steve");
        assertEquals(List.of("get", "Ocean Drive", "Steve"), r.tokens());
        assertFalse(r.unterminatedQuote());
    }

    @Test void unquotedWords() {
        assertEquals(List.of("get", "Ocean", "Drive"), ArgTokenizer.tokenize("get Ocean Drive").tokens());
    }

    @Test void unterminatedQuoteIsLenient() {
        var r = ArgTokenizer.tokenize("get \"Ocean Dri");
        assertEquals(List.of("get", "Ocean Dri"), r.tokens());
        assertTrue(r.unterminatedQuote());
    }

    @Test void escapesAndEmpty() {
        assertEquals(List.of("say \"hi\""), ArgTokenizer.tokenize("\"say \\\"hi\\\"\"").tokens());
        assertTrue(ArgTokenizer.tokenize("").tokens().isEmpty());
        assertTrue(ArgTokenizer.tokenize("   ").tokens().isEmpty());
        assertEquals(List.of(""), ArgTokenizer.tokenize("\"\"").tokens());
    }

    @Test void extraSpaces() {
        assertEquals(List.of("a", "b c", "d"), ArgTokenizer.tokenize("  a   \"b c\"   d ").tokens());
    }
}
