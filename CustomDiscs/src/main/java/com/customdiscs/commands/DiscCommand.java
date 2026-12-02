package com.customdiscs.commands;

import com.customdiscs.audio.AudioConverter;
import com.customdiscs.config.Settings;
import com.customdiscs.discs.DiscItems;
import com.customdiscs.discs.DiscRecord;
import com.customdiscs.discs.DiscRegistry;
import com.customdiscs.discs.DiscSynchronizer.SyncResult;
import com.customdiscs.discs.SyncService;
import com.customdiscs.jukebox.BlockKey;
import com.customdiscs.jukebox.JukeboxManager;
import com.customdiscs.jukebox.PlaybackSession;
import com.customdiscs.resourcepack.PackResult;
import com.customdiscs.resourcepack.ResourcePackDelivery;
import com.customdiscs.statistics.StatisticsManager;
import com.customdiscs.util.ArgTokenizer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.text.DateFormat;
import java.util.*;
import java.util.logging.Level;
import java.util.stream.Collectors;

/** The /disc command and its tab completion. Runs on the main thread. */
public final class DiscCommand implements CommandExecutor, TabCompleter {
    public static final String USE = "customdiscs.use";
    public static final String GIVE = "customdiscs.give";
    public static final String ADMIN = "customdiscs.admin";

    private record Help(String sub, String usage, String desc, String perm) {}

    private static final List<Help> HELP = List.of(
            new Help("help", "/disc help", "Show this list", USE),
            new Help("get", "/disc get <name>", "Get a custom disc", USE),
            new Help("get", "/disc get <name> <player>", "Give a custom disc to another player", GIVE),
            new Help("list", "/disc list [page]", "List all available discs", USE),
            new Help("info", "/disc info <name>", "Details about a disc", USE),
            new Help("top", "/disc top", "Most played discs", USE),
            new Help("stats", "/disc stats", "Overall and per-disc statistics", USE),
            new Help("pack", "/disc pack", "Resource pack status and hosting instructions", USE),
            new Help("pack", "/disc pack send [player]", "Send the pack now (needs delivery configured)", ADMIN),
            new Help("stop", "/disc stop [all]", "Stop your jukebox playback", USE),
            new Help("reload", "/disc reload", "Reload config, rescan music/textures, rebuild the pack", ADMIN));

    private static final List<String> SUBS = List.of("help", "get", "list", "info", "top", "stats", "pack", "stop", "reload");

    private final JavaPlugin plugin;
    private final Settings settings;
    private final DiscRegistry registry;
    private final DiscItems items;
    private final StatisticsManager stats;
    private final JukeboxManager jukebox;
    private final SyncService sync;
    private final ResourcePackDelivery delivery;

    public DiscCommand(JavaPlugin plugin, Settings settings, DiscRegistry registry, DiscItems items,
                       StatisticsManager stats, JukeboxManager jukebox, SyncService sync, ResourcePackDelivery delivery) {
        this.plugin = plugin;
        this.settings = settings;
        this.registry = registry;
        this.items = items;
        this.stats = stats;
        this.jukebox = jukebox;
        this.sync = sync;
        this.delivery = delivery;
    }

    // ------------------------------------------------------------------ dispatch

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        try {
            List<String> t = ArgTokenizer.tokenize(String.join(" ", args)).tokens();
            if (t.isEmpty()) { help(sender); return true; }
            String sub = t.get(0).toLowerCase(Locale.ROOT);
            List<String> rest = t.subList(1, t.size());
            if (!sender.hasPermission(USE)) {
                sender.sendMessage(Msg.error("You do not have permission to use CustomDiscs."));
                return true;
            }
            switch (sub) {
                case "help", "?" -> help(sender);
                case "get" -> get(sender, rest);
                case "list" -> list(sender, rest);
                case "info" -> info(sender, rest);
                case "top" -> top(sender);
                case "stats" -> statistics(sender);
                case "pack" -> pack(sender, rest);
                case "stop" -> stop(sender, rest);
                case "reload" -> reload(sender);
                default -> sender.sendMessage(Msg.error("Unknown subcommand '" + sub + "'. Use /disc help."));
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Error while running /disc " + String.join(" ", args), e);
            sender.sendMessage(Msg.error("An internal error occurred; see the server console."));
        }
        return true;
    }

    private boolean need(CommandSender s, String perm) {
        if (s.hasPermission(perm)) return true;
        s.sendMessage(Msg.error("You do not have permission (" + perm + ")."));
        return false;
    }

    // ------------------------------------------------------------------ help

    private void help(CommandSender s) {
        s.sendMessage(Msg.title("CustomDiscs commands"));
        for (Help h : HELP) {
            boolean can = s.hasPermission(h.perm());
            s.sendMessage(Component.text(h.usage(), can ? NamedTextColor.YELLOW : NamedTextColor.DARK_GRAY)
                    .append(Component.text(" - " + h.desc(), NamedTextColor.GRAY))
                    .append(Component.text(" [" + h.perm() + "]", NamedTextColor.DARK_GRAY)));
        }
        s.sendMessage(Component.text("Names with spaces need quotes: /disc get \"Ocean Drive\"", NamedTextColor.GRAY));
    }

    // ------------------------------------------------------------------ get

    private void get(CommandSender sender, List<String> a) {
        if (a.isEmpty()) { sender.sendMessage(Msg.error("Usage: /disc get <name> [player]")); return; }

        // Whole input is a disc name -> for yourself. Otherwise the last word is the target player.
        String whole = String.join(" ", a);
        List<DiscRecord> matches = registry.findMatches(whole, true);
        String targetName = null;
        String nameQuery = whole;
        if (matches.isEmpty() && a.size() >= 2) {
            nameQuery = String.join(" ", a.subList(0, a.size() - 1));
            targetName = a.get(a.size() - 1);
            matches = registry.findMatches(nameQuery, true);
        }
        if (matches.isEmpty()) {
            sender.sendMessage(Msg.error("No available disc matches '" + nameQuery + "'. Use /disc list."));
            return;
        }
        if (matches.size() > 1) {
            sender.sendMessage(Msg.error("Several discs match '" + nameQuery + "': " + names(matches, 6)
                    + ". Use the full name in quotes."));
            return;
        }
        DiscRecord disc = matches.get(0);

        Player target;
        if (targetName != null) {
            target = Bukkit.getPlayerExact(targetName);
            if (target == null) { sender.sendMessage(Msg.error("Player '" + targetName + "' is not online.")); return; }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sender.sendMessage(Msg.error("The console must name a player: /disc get <name> <player>"));
            return;
        }

        boolean self = sender instanceof Player p && p.getUniqueId().equals(target.getUniqueId());
        if (self) {
            String perm = settings.publicGet() ? USE : GIVE;
            if (!need(sender, perm)) return;
        } else if (!need(sender, GIVE)) {
            return;
        }

        ItemStack item = items.create(disc);
        Map<Integer, ItemStack> left = target.getInventory().addItem(item);
        for (ItemStack rest : left.values()) target.getWorld().dropItem(target.getLocation(), rest);
        if (self) {
            sender.sendMessage(Msg.ok("You received the disc \"" + disc.displayName() + "\"."));
        } else {
            sender.sendMessage(Msg.ok("Gave \"" + disc.displayName() + "\" to " + target.getName() + "."));
            target.sendMessage(Msg.ok("You received the disc \"" + disc.displayName() + "\" from " + sender.getName() + "."));
        }
    }

    // ------------------------------------------------------------------ list / info

    private void list(CommandSender s, List<String> a) {
        List<DiscRecord> all = registry.available();
        if (all.isEmpty()) {
            s.sendMessage(Msg.info("No discs registered. Put .mp3/.ogg files in plugins/CustomDiscs/music/ and run /disc reload."));
            return;
        }
        int perPage = 10;
        int pages = (all.size() + perPage - 1) / perPage;
        int page = 1;
        if (!a.isEmpty()) {
            try { page = Integer.parseInt(a.get(0)); } catch (NumberFormatException e) {
                s.sendMessage(Msg.error("Page must be a number.")); return;
            }
        }
        page = Math.max(1, Math.min(pages, page));
        s.sendMessage(Msg.title("Custom discs (" + all.size() + ") page " + page + "/" + pages));
        for (DiscRecord d : all.subList((page - 1) * perPage, Math.min(all.size(), page * perPage))) {
            s.sendMessage(Component.text("- ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(d.displayName(), settings.nameColor())
                            .clickEvent(ClickEvent.suggestCommand("/disc get \"" + d.displayName() + "\""))
                            .hoverEvent(HoverEvent.showText(Component.text("Click to prepare /disc get"))))
                    .append(Component.text("  " + Msg.duration(d.durationSeconds()) + "  id: " + d.id(), NamedTextColor.GRAY)));
        }
        int gone = registry.unavailableCount();
        if (gone > 0) s.sendMessage(Component.text(gone + " removed disc(s) are hidden (statistics are kept).", NamedTextColor.DARK_GRAY));
        if (page < pages) s.sendMessage(Component.text("Next page: /disc list " + (page + 1), NamedTextColor.GRAY));
    }

    private void info(CommandSender s, List<String> a) {
        if (a.isEmpty()) { s.sendMessage(Msg.error("Usage: /disc info <name>")); return; }
        DiscRecord d = resolve(s, String.join(" ", a), false);
        if (d == null) return;
        s.sendMessage(Msg.title(d.displayName()));
        s.sendMessage(Msg.kv("Internal ID", d.id()));
        s.sendMessage(Msg.kv("Duration", Msg.duration(d.durationSeconds())));
        String fmt = d.sourceFormat().isEmpty() ? "?" : d.sourceFormat().toUpperCase(Locale.ROOT);
        s.sendMessage(Msg.kv("Audio format", fmt.equals("OGG") ? "OGG Vorbis" : fmt + " (converted to OGG Vorbis)"));
        s.sendMessage(Msg.kv("Texture", describeTexture(d.texture())));
        s.sendMessage(Msg.kv("Play count", String.valueOf(stats.plays(d.id()))));
        long last = stats.lastPlayed(d.id());
        if (last > 0) s.sendMessage(Msg.kv("Last played", DateFormat.getDateTimeInstance().format(new Date(last))));
        s.sendMessage(Msg.kv("Music file", d.sourceFile() + (d.available() ? " (available)" : " (MISSING - disc no longer obtainable)")));
    }

    private static String describeTexture(String ref) {
        if (ref == null || ref.equals("default")) return "default (vanilla disc look)";
        if (ref.startsWith("specific:")) return ref.substring(9) + " (specific)";
        if (ref.startsWith("random:")) return ref.substring(7) + " (random)";
        return ref;
    }

    // ------------------------------------------------------------------ top / stats

    private void top(CommandSender s) {
        if (!settings.statsEnabled()) { s.sendMessage(Msg.info("Statistics are disabled in config.yml.")); return; }
        List<StatisticsManager.Entry> r = stats.ranking().stream().filter(e -> e.plays() > 0).toList();
        if (r.isEmpty()) { s.sendMessage(Msg.info("No custom disc has been played yet.")); return; }
        s.sendMessage(Msg.title("Most played discs"));
        int n = Math.min(settings.topSize(), r.size());
        for (int i = 0; i < n; i++) {
            StatisticsManager.Entry e = r.get(i);
            s.sendMessage(Component.text((i + 1) + ". ", NamedTextColor.GOLD)
                    .append(Component.text(e.name(), NamedTextColor.WHITE))
                    .append(Component.text(" - " + e.plays() + (e.plays() == 1 ? " play" : " plays") + removedTag(e.id()), NamedTextColor.GRAY)));
        }
    }

    private void statistics(CommandSender s) {
        if (!settings.statsEnabled()) { s.sendMessage(Msg.info("Statistics are disabled in config.yml.")); return; }
        List<StatisticsManager.Entry> r = stats.ranking();
        s.sendMessage(Msg.title("CustomDiscs statistics"));
        s.sendMessage(Msg.kv("Total plays", String.valueOf(stats.totalPlays())));
        s.sendMessage(Msg.kv("Available discs", String.valueOf(registry.available().size())));
        s.sendMessage(Msg.kv("Removed discs", String.valueOf(registry.unavailableCount())));
        s.sendMessage(Msg.kv("Discs ever played", String.valueOf(r.stream().filter(e -> e.plays() > 0).count())));
        s.sendMessage(Msg.kv("Jukeboxes playing now", String.valueOf(jukebox.activeCount())));
        List<StatisticsManager.Entry> played = r.stream().filter(e -> e.plays() > 0).toList();
        int n = Math.min(settings.statsRows(), played.size());
        for (int i = 0; i < n; i++) {
            StatisticsManager.Entry e = played.get(i);
            s.sendMessage(Component.text("  " + e.name(), NamedTextColor.WHITE)
                    .append(Component.text(": " + e.plays() + removedTag(e.id()), NamedTextColor.GRAY)));
        }
        if (played.size() > n) s.sendMessage(Component.text("  ... and " + (played.size() - n) + " more", NamedTextColor.DARK_GRAY));
    }

    private String removedTag(String id) {
        DiscRecord d = registry.get(id);
        return d == null || !d.available() ? " (removed)" : "";
    }

    // ------------------------------------------------------------------ pack

    private void pack(CommandSender s, List<String> a) {
        if (!a.isEmpty() && a.get(0).equalsIgnoreCase("send")) {
            if (!need(s, ADMIN)) return;
            Player target;
            if (a.size() >= 2) {
                target = Bukkit.getPlayerExact(a.get(1));
                if (target == null) { s.sendMessage(Msg.error("Player '" + a.get(1) + "' is not online.")); return; }
            } else if (s instanceof Player p) {
                target = p;
            } else {
                s.sendMessage(Msg.error("Usage: /disc pack send <player>")); return;
            }
            String problem = delivery.send(target);
            s.sendMessage(problem == null ? Msg.ok("Resource pack sent to " + target.getName() + ".")
                    : Msg.error("Cannot send the pack: " + problem + "."));
            return;
        }
        PackResult p = sync.pack();
        s.sendMessage(Msg.title("Resource pack"));
        if (sync.isBusy()) s.sendMessage(Msg.warn("A scan is currently running; this may change in a moment."));
        if (p.timestamp() == 0) {
            s.sendMessage(Msg.kv("Status", "not generated yet"));
        } else if (p.success()) {
            s.sendMessage(Msg.kv("Status", "generated successfully (" + p.discCount() + " disc(s)), "
                    + DateFormat.getDateTimeInstance().format(new Date(p.timestamp()))));
            s.sendMessage(Msg.kv("File", p.zip().toAbsolutePath().toString()));
            s.sendMessage(Msg.kv("Size", String.format(Locale.ROOT, "%.2f MB", p.sizeBytes() / 1048576.0)));
            s.sendMessage(Msg.kv("SHA-1", p.sha1()));
            s.sendMessage(Msg.kv("Ready for hosting", "yes"));
        } else {
            s.sendMessage(Msg.kv("Status", "FAILED: " + p.error()));
            s.sendMessage(Msg.kv("Ready for hosting", "no"));
        }
        String problem = delivery.problem();
        s.sendMessage(Msg.kv("Plugin delivery", problem == null ? "active" : "inactive - " + problem));
        s.sendMessage(Component.text("The plugin only GENERATES the ZIP; it does not host it. To use it:", NamedTextColor.GRAY));
        s.sendMessage(Component.text(" 1. Upload the ZIP to a host with a direct HTTPS download link.", NamedTextColor.GRAY));
        s.sendMessage(Component.text(" 2. Either set resource-pack=<url> and resource-pack-sha1=<SHA-1 above> in server.properties,", NamedTextColor.GRAY));
        s.sendMessage(Component.text("    or set resource-pack.delivery.enabled/url in this plugin's config.yml (not both).", NamedTextColor.GRAY));
        s.sendMessage(Component.text(" 3. Re-upload after every change; the SHA-1 changes whenever songs/textures change.", NamedTextColor.GRAY));
    }

    // ------------------------------------------------------------------ stop

    private void stop(CommandSender s, List<String> a) {
        if (!(s instanceof Player p)) { s.sendMessage(Msg.error("Only players can use /disc stop.")); return; }
        boolean admin = p.hasPermission(ADMIN);

        if (!a.isEmpty() && a.get(0).equalsIgnoreCase("all")) {
            List<PlaybackSession> own = jukebox.sessionsOf(p.getUniqueId());
            if (own.isEmpty()) { p.sendMessage(Msg.info("You have no playing custom jukeboxes.")); return; }
            for (PlaybackSession ps : own) jukebox.stop(ps.key(), true, "stopped by " + p.getName());
            p.sendMessage(Msg.ok("Stopped " + own.size() + " jukebox(es) you started."));
            return;
        }

        PlaybackSession target = null;
        Block looking = p.getTargetBlockExact(6);
        if (looking != null && looking.getType() == Material.JUKEBOX) {
            PlaybackSession ps = jukebox.get(BlockKey.of(looking));
            if (ps != null) {
                if (!p.getUniqueId().equals(ps.starter()) && !admin) {
                    p.sendMessage(Msg.error("That jukebox was started by someone else."));
                    return;
                }
                target = ps;
            }
        }
        int ownCount = 0;
        if (target == null) {
            List<PlaybackSession> own = jukebox.sessionsOf(p.getUniqueId());
            ownCount = own.size();
            double best = Double.MAX_VALUE;
            Location pl = p.getLocation();
            for (PlaybackSession ps : own) {
                double dist = ps.key().world().equals(p.getWorld().getUID())
                        ? pl.distanceSquared(new Location(p.getWorld(), ps.key().x(), ps.key().y(), ps.key().z()))
                        : Double.MAX_VALUE / 2;
                if (target == null || dist < best) { target = ps; best = dist; }
            }
        }
        if (target == null) {
            p.sendMessage(Msg.info("No custom jukebox of yours is playing. Look at a jukebox, or start one first."));
            return;
        }
        jukebox.stop(target.key(), true, "stopped by " + p.getName());
        p.sendMessage(Msg.ok("Stopped \"" + target.discName() + "\" at " + target.key() + ". The disc stays in the jukebox; take it out and re-insert it to play again."));
        if (ownCount > 1) p.sendMessage(Msg.info((ownCount - 1) + " other jukebox(es) of yours are still playing. Use /disc stop all to stop them too."));
    }

    // ------------------------------------------------------------------ reload

    private void reload(CommandSender s) {
        if (!need(s, ADMIN)) return;
        settings.reload();
        if (sync.isBusy()) s.sendMessage(Msg.info("A scan is already running; your reload is queued behind it."));
        s.sendMessage(Msg.info("Config reloaded. Scanning music/textures and rebuilding the pack in the background..."));
        sync.requestSync(res -> reportReload(s, res));
    }

    private void reportReload(CommandSender s, SyncResult r) {
        if (r == null) { s.sendMessage(Msg.error("The scan failed unexpectedly; see the server console.")); return; }
        long avail = r.discs().values().stream().filter(DiscRecord::available).count();
        s.sendMessage(Msg.ok("Reload complete: " + avail + " disc(s) available (+" + r.added() + " new, ~" + r.updated()
                + " updated, -" + r.removed() + " removed, " + r.failed() + " failed)."));
        if (!r.ffmpegAvailable()) {
            s.sendMessage(Msg.error("FFmpeg is not usable: " + r.ffmpegProblem()));
            s.sendMessage(Msg.warn(AudioConverter.installHelp()));
        }
        for (int i = 0; i < Math.min(5, r.warnings().size()); i++) s.sendMessage(Msg.warn(r.warnings().get(i)));
        if (r.warnings().size() > 5) s.sendMessage(Msg.warn("... " + (r.warnings().size() - 5) + " more warning(s) in the console."));
        if (r.pack().success()) s.sendMessage(Msg.info("Resource pack rebuilt. SHA-1: " + r.pack().sha1() + " (see /disc pack)"));
        else s.sendMessage(Msg.error("Resource pack not built: " + r.pack().error()));
    }

    // ------------------------------------------------------------------ helpers

    private DiscRecord resolve(CommandSender s, String query, boolean availableOnly) {
        List<DiscRecord> m = registry.findMatches(query, availableOnly);
        if (m.isEmpty()) { s.sendMessage(Msg.error("No disc matches '" + query + "'. Use /disc list.")); return null; }
        if (m.size() > 1) {
            s.sendMessage(Msg.error("Several discs match '" + query + "': " + names(m, 6) + ". Use the full name in quotes."));
            return null;
        }
        return m.get(0);
    }

    private static String names(List<DiscRecord> list, int max) {
        String joined = list.stream().limit(max).map(DiscRecord::displayName).collect(Collectors.joining(", "));
        return list.size() > max ? joined + ", ..." : joined;
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        try {
            if (!sender.hasPermission(USE)) return List.of();
            if (args.length <= 1) {
                String pre = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
                return SUBS.stream().filter(x -> x.startsWith(pre))
                        .filter(x -> !x.equals("reload") || sender.hasPermission(ADMIN)).toList();
            }
            String sub = args[0].toLowerCase(Locale.ROOT);
            String[] tail = Arrays.copyOfRange(args, 1, args.length);
            switch (sub) {
                case "get":
                    return completeGet(sender, tail);
                case "info":
                    return completeNames(tail, false);
                case "list":
                    return List.of();
                case "stop":
                    return tail.length == 1 && "all".startsWith(tail[0].toLowerCase(Locale.ROOT)) ? List.of("all") : List.of();
                case "pack":
                    if (!sender.hasPermission(ADMIN)) return List.of();
                    if (tail.length == 1) return "send".startsWith(tail[0].toLowerCase(Locale.ROOT)) ? List.of("send") : List.of();
                    if (tail.length == 2 && tail[0].equalsIgnoreCase("send")) return players(tail[1]);
                    return List.of();
                default:
                    return List.of();
            }
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<String> completeGet(CommandSender sender, String[] tail) {
        String raw = String.join(" ", tail);
        // After a closed quote -> player names
        if (raw.startsWith("\"")) {
            int close = raw.indexOf('"', 1);
            if (close >= 0 && close < raw.length() - 1) {
                return sender.hasPermission(GIVE) ? players(tail[tail.length - 1]) : List.of();
            }
        } else if (tail.length >= 2 && !registry.findMatches(String.join(" ", Arrays.copyOf(tail, tail.length - 1)), true).isEmpty()
                && sender.hasPermission(GIVE)) {
            return players(tail[tail.length - 1]);
        }
        return completeNames(tail, true);
    }

    /** Completes disc names, quoting names that contain spaces. Works word by word like Bukkit expects. */
    private List<String> completeNames(String[] tail, boolean availableOnly) {
        String raw = String.join(" ", tail);
        boolean quoted = raw.startsWith("\"");
        String partial = quoted ? raw.substring(1) : raw;
        if (quoted && partial.contains("\"")) return List.of();
        int spaces = (int) partial.chars().filter(c -> c == ' ').count();
        String p = partial.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (DiscRecord d : registry.snapshot().values()) {
            if (availableOnly && !d.available()) continue;
            String name = d.displayName();
            if (!name.toLowerCase(Locale.ROOT).startsWith(p)) continue;
            String[] words = name.split(" ");
            if (spaces >= words.length) continue;
            String rest = String.join(" ", Arrays.copyOfRange(words, spaces, words.length));
            if (quoted || spaces > 0) out.add(quoted ? rest + "\"" : rest);
            else out.add(name.contains(" ") ? "\"" + name + "\"" : name);
        }
        Collections.sort(out);
        return out.size() > 50 ? out.subList(0, 50) : out;
    }

    private static List<String> players(String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(p)).sorted().toList();
    }
}
