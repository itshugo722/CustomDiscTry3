package com.customdiscs.commands;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.Locale;

/** Small helpers for consistent chat output. */
public final class Msg {
    private Msg() {}

    private static final Component PREFIX = Component.text("[CustomDiscs] ", NamedTextColor.GOLD);

    public static Component info(String s) { return PREFIX.append(Component.text(s, NamedTextColor.GRAY)); }
    public static Component ok(String s) { return PREFIX.append(Component.text(s, NamedTextColor.GREEN)); }
    public static Component warn(String s) { return PREFIX.append(Component.text(s, NamedTextColor.YELLOW)); }
    public static Component error(String s) { return PREFIX.append(Component.text(s, NamedTextColor.RED)); }

    public static Component title(String s) { return Component.text("=== " + s + " ===", NamedTextColor.GOLD); }

    public static Component kv(String key, String value) {
        return Component.text(key + ": ", NamedTextColor.GRAY).append(Component.text(value, NamedTextColor.WHITE));
    }

    /** 185.4 -> "3:05" */
    public static String duration(double seconds) {
        long s = Math.round(seconds);
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }
}
