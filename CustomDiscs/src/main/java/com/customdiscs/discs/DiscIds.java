package com.customdiscs.discs;

import java.text.Normalizer;
import java.util.Locale;

/** Stable ID / display-name derivation from music file names. */
public final class DiscIds {
    private DiscIds() {}

    /** "Ocean Drive" / "ocean drive" / "ocean_drive" -> "ocean_drive". Always [a-z0-9_]+ and never empty. */
    public static String toId(String baseName) {
        String s = Normalizer.normalize(baseName, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        s = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
        s = trimUnderscores(s);
        if (s.length() > 64) s = trimUnderscores(s.substring(0, 64));
        if (s.isEmpty()) s = "disc_" + Integer.toHexString(baseName.hashCode());
        return s;
    }

    /** "ocean drive" -> "Ocean Drive"; names that already contain capitals are kept as typed. */
    public static String toDisplayName(String baseName) {
        String s = baseName.replace('_', ' ').replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return baseName;
        if (!s.equals(s.toLowerCase(Locale.ROOT))) return s;
        StringBuilder sb = new StringBuilder(s.length());
        boolean up = true;
        for (char c : s.toCharArray()) {
            sb.append(up ? Character.toTitleCase(c) : c);
            up = c == ' ' || c == '(' || c == '[' || c == '-';
        }
        return sb.toString();
    }

    /** Key for fuzzy matching user input against names: lowercase letters/digits only. */
    public static String matchKey(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "");
    }

    private static String trimUnderscores(String s) {
        int a = 0, b = s.length();
        while (a < b && s.charAt(a) == '_') a++;
        while (b > a && s.charAt(b - 1) == '_') b--;
        return s.substring(a, b);
    }
}
