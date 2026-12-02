package com.customdiscs.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a command line into tokens, honouring double quotes so that
 * {@code get "Ocean Drive" Steve} becomes [get, Ocean Drive, Steve].
 * Inside quotes, {@code \"} and {@code \\} are escapes.
 */
public final class ArgTokenizer {
    private ArgTokenizer() {}

    public record Result(List<String> tokens, boolean unterminatedQuote) {}

    public static Result tokenize(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuote = false;
        boolean hasToken = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (inQuote) {
                if (c == '\\' && i + 1 < input.length()
                        && (input.charAt(i + 1) == '"' || input.charAt(i + 1) == '\\')) {
                    cur.append(input.charAt(++i));
                } else if (c == '"') {
                    inQuote = false;
                } else {
                    cur.append(c);
                }
            } else if (c == '"') {
                inQuote = true;
                hasToken = true;
            } else if (Character.isWhitespace(c)) {
                if (hasToken) {
                    tokens.add(cur.toString());
                    cur.setLength(0);
                    hasToken = false;
                }
            } else {
                cur.append(c);
                hasToken = true;
            }
        }
        if (hasToken) tokens.add(cur.toString());
        return new Result(tokens, inQuote);
    }
}
