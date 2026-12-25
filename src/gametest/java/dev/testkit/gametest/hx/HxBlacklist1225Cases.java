package dev.testkit.gametest.hx;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static dev.testkit.gametest.hx.HxJoinerStats1225Cases.*;
import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Player Blacklist (mod sweepfeat-blacklist-1225): the player's own list of people they do not want in a party.
 * <ul>
 *   <li>1225-hx-blacklist-warn: a listed player who joins gets one red line with the reason, again after leaving and
 *       coming back; a new name on a listed account is found, another account under a listed name is not; a listed member
 *       of a party you join is named too; nobody else, a forged line and OFF print nothing.</li>
 *   <li>1225-hx-blacklist-kick: Kick On Join OFF sends nothing; ON sends one /p kick per listed joiner, 3 s apart, with
 *       Auto Kick OFF and with it ON; none in someone else's party, in a dungeon, for a member already there, or once
 *       the switch is turned off.</li>
 *   <li>1225-hx-blacklist-list: every switch starts OFF; /blacklist add and remove, the file and what a broken one keeps,
 *       the limits, that profiles share the file and bug reports leave it out, and Joiner Stats' [Blacklist] button.</li>
 * </ul>
 */
public final class HxBlacklist1225Cases {

    static final String LIST = "blacklist.PlayerBlacklist";
    private static final String ALERTS = "util.Alerts";
    private static final String ON_LIST = " is on your blacklist";
    private static final UUID MOVED = UUID.fromString("22222222-3333-4444-8555-666666666666");
    private static final UUID TAKER = UUID.fromString("33333333-4444-4555-8666-777777777777");

    private HxBlacklist1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-blacklist-warn", HxBlacklist1225Cases::warn);
        s.test("1225-hx-blacklist-kick", HxBlacklist1225Cases::kick);
        s.test("1225-hx-blacklist-list", HxBlacklist1225Cases::list);
    }

    // ---- shared with the menu and ui cases of 1225 --------------------------------------------------------------------

    public static Object cfg() {
        return Mod.field(LIST, "CFG");
    }

    /** Client thread: the list with only {@code entries} ("NAME reason") on it, and the switches. Returns the file as it was. */
    public static byte[] take(boolean enabled, boolean kick, String... entries) {
        byte[] was = bytes(file());
        write(file(), null);
        Mod.staticCall(LIST, "load");
        for (String e : entries) {
            add(e);
        }
        Mod.call(cfg(), "setEnabled", enabled);
        Mod.call(cfg(), "set", "sound", false);
        Mod.call(cfg(), "set", "kickOnJoin", kick);
        return was;
    }

    /** Client thread: undoes {@link #take}. */
    public static void giveBack(byte[] was) {
        write(file(), was);
        Mod.staticCall(LIST, "load");
        Mod.call(cfg(), "load");
    }

    /** Client thread: "NAME reason". */
    public static void add(String entry) {
        String[] p = entry.split(" ", 2);
        if (Mod.staticCall(LIST, "add", p[0], p.length > 1 ? p[1] : "") == null) {
            throw new AssertionError("could not list " + entry);
        }
    }

    /** Client thread: the list as "NAME reason", oldest first. */
    public static List<String> entries() {
        return ((List<?>) Mod.staticCall(LIST, "entries")).stream()
                .map(e -> (Mod.call(e, "name") + " " + Mod.call(e, "reason")).strip()).toList();
    }

    public static Path file() {
        return (Path) Mod.field(LIST, "FILE");
    }

    /** The file once every pending write is out; null when there is none. */
    public static byte[] bytes(Path file) {
        Mod.staticCall("shared.SharedWriter", "drain", 20_000L);
        try {
            return Files.exists(file) ? Files.readAllBytes(file) : null;
        } catch (IOException e) {
            throw new AssertionError("read " + file, e);
        }
    }

    private static void write(Path file, byte[] content) {
        Mod.staticCall("shared.SharedWriter", "drain", 20_000L);
        try {
            if (content == null) {
                Files.deleteIfExists(file);
            } else {
                Files.createDirectories(file.getParent());
                Files.write(file, content);
            }
        } catch (IOException e) {
            throw new AssertionError("write " + file, e);
        }
    }

    /** An empty list with these switches, Auto Kick off, and no Skyblock Only gate. */
    private static Settings on(Session c, boolean enabled, boolean kick) {
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        byte[][] was = new byte[1][];
        return new Settings(c).with(AK_CFG, "Enabled", false).custom(() -> {
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            was[0] = take(enabled, kick);
        }, () -> {
            giveBack(was[0]);
            Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
        });
    }

    private static void left(Session c, String name) {
        c.hx().chat("§b[MVP+] " + name + " §ehas left the party.");
        c.ctx().waitTicks(3);
    }

    private static List<String> warnings(Session c) {
        return said(c, ON_LIST);
    }

    /** Sends {@code line} and checks what it warned: exactly {@code want}, or nothing when that is null. */
    private static void warns(Session c, String line, String want) {
        int before = warnings(c).size();
        c.hx().chat(line);
        if (want != null) {
            c.waitUntil("a warning after \"" + line + "\"", mc -> warnings(c).size() > before, 100);
        }
        c.ctx().waitTicks(want == null ? 20 : 8);
        List<String> now = warnings(c);
        List<String> fresh = now.subList(0, now.size() - before);
        c.check(want == null ? fresh.isEmpty() : fresh.size() == 1 && fresh.get(0).equals("[Blacklist] " + want),
                "\"" + line + "\" warned " + fresh + ", wanted " + (want == null ? "nothing" : want));
    }

    // ---- 1225-hx-blacklist-warn ---------------------------------------------------------------------------------------

    private static void warn(Session c) {
        try (Settings set = on(c, true, false)) {
            hub(c);
            c.hx().stub(null, "p");
            c.ctx().runOnClient(mc -> {
                add("HxBad left at 4/5");
                add("HxPlain");
            });
            int sounds = c.onClient(mc -> (Integer) Mod.staticCall(ALERTS, "soundsPlayed"));
            warns(c, join("HxBad", "Mage", 45), "HxBad is on your blacklist: left at 4/5");
            warns(c, join("HxPlain", "Tank", 30), "HxPlain is on your blacklist");
            warns(c, join("HxGood", "Healer", 30), null);
            // Still in the party: named once. Back after leaving: again, and any join line counts.
            warns(c, "§eParty Members: §b[MVP+] HxBad§a ● §7HxGood§a ●", null);
            left(c, "HxBad");
            warns(c, "§b[MVP+] HxBad §ejoined the party.", "HxBad is on your blacklist: left at 4/5");
            c.check(c.onClient(mc -> (Integer) Mod.staticCall(ALERTS, "soundsPlayed")) == sounds, "a warning made a sound with Warning Sound OFF");
            c.ctx().runOnClient(mc -> Mod.call(cfg(), "set", "sound", true));
            left(c, "HxBad");
            warns(c, join("HxBad", "Mage", 45), "HxBad is on your blacklist: left at 4/5");
            c.check(c.onClient(mc -> (Integer) Mod.staticCall(ALERTS, "soundsPlayed")) == sounds + 1, "Warning Sound ON made no sound");

            // The account behind the name: a listed one that changed names, and another one now using a listed name.
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("players.PlayerNames", "noteKnown", MOVED, "HxOldName");
                add("HxOldName scammed me");
                Mod.staticCall("players.PlayerNames", "noteKnown", MOVED, "HxNewName");
                Mod.staticCall("players.PlayerNames", "noteKnown", TAKER, "HxOldName");
            });
            warns(c, join("HxNewName", "Archer", 40), "HxNewName is on your blacklist as HxOldName: scammed me");
            warns(c, join("HxOldName", "Archer", 40), null);

            // Other people's text around a join line, and the switch OFF.
            left(c, "HxPlain");
            warns(c, "§7[VIP] HxEvil§f: Party Finder > HxPlain joined the dungeon group! (Mage Level 45)", null);
            warns(c, "§9Party §8> §b[MVP+] HxGood§f: [MVP+] HxPlain joined the party.", null);
            c.ctx().runOnClient(mc -> Mod.call(cfg(), "setEnabled", false));
            warns(c, join("HxPlain", "Tank", 30), null);
            left(c, "HxPlain");
            c.ctx().runOnClient(mc -> Mod.call(cfg(), "setEnabled", true));
            warns(c, join("HxPlain", "Tank", 30), "HxPlain is on your blacklist"); // that silence was the switch

            // Someone else's party: whoever is already in it.
            c.hx().chat("You have joined [MVP+] SomeLeader's party!");
            warns(c, "§eYou'll be partying with: §a[VIP] HxBad§e, §b[MVP+] HxGood", "HxBad is on your blacklist: left at 4/5");
            assertNoCommand(c, 10, "p kick", "party kick");
            c.note("warned with the reason, once per stay, by account across a name change; silent for others, forgeries and OFF: " + warnings(c));
        } finally {
            forget(c);
            hub(c);
        }
    }

    // ---- 1225-hx-blacklist-kick ---------------------------------------------------------------------------------------

    private static List<String> kicks(Session c) {
        return commandsStarting(c, "p kick");
    }

    private static void kick(Session c) {
        try (Settings set = on(c, true, false)) {
            hub(c);
            c.hx().stub(null, "p");
            c.ctx().runOnClient(mc -> {
                add("HxBad griefer");
                add("HxWorse");
                add("HxThird");
            });
            warns(c, join("HxBad", "Mage", 45), "HxBad is on your blacklist: griefer");
            assertNoCommand(c, 40, "p kick");
            left(c, "HxBad");

            // ON, Auto Kick itself off: one kick each, 3 s apart.
            c.ctx().runOnClient(mc -> Mod.call(cfg(), "set", "kickOnJoin", true));
            warns(c, join("HxBad", "Mage", 45), "HxBad is on your blacklist: griefer - kicking.");
            c.waitUntil("the kick of HxBad", mc -> !kicks(c).isEmpty(), 100);
            long first = System.nanoTime();
            warns(c, join("HxWorse", "Tank", 20), "HxWorse is on your blacklist - kicking.");
            c.waitUntil("the kick of HxWorse", mc -> kicks(c).size() > 1, 120);
            long gap = (System.nanoTime() - first) / 1_000_000;
            c.ctx().waitTicks(80);
            c.check(kicks(c).equals(List.of("p kick HxBad", "p kick HxWorse")), "two listed joiners sent " + kicks(c));
            c.check(gap >= 2_500, "the second kick went " + gap + " ms after the first, inside Auto Kick's 3 s gap");
            left(c, "HxBad");
            left(c, "HxWorse");

            // Turned off with a kick still waiting its turn: that one never goes.
            c.hx().chat(join("HxBad", "Mage", 45));
            c.waitUntil("the third kick", mc -> kicks(c).size() == 3, 100);
            c.hx().chat(join("HxWorse", "Tank", 20));
            c.ctx().waitTicks(10);
            c.ctx().runOnClient(mc -> Mod.call(cfg(), "set", "kickOnJoin", false));
            c.ctx().waitTicks(90);
            c.check(kicks(c).size() == 3, "a kick went out after Kick On Join was turned off: " + kicks(c));
            c.ctx().runOnClient(mc -> Mod.call(cfg(), "set", "kickOnJoin", true));
            left(c, "HxBad");
            left(c, "HxWorse");

            // Auto Kick ON and too slow for it as well: still one kick, and Auto Kick has nothing to say.
            stats(c, "HxThird", 30, 2, null, 0, "s_plus floor_7 14:00");
            try (Settings ak = HxJoinerStats1225Cases.on(c, false, false, "F7").with(AK_CFG, "Enabled", true)) {
                warns(c, join("HxThird", "Healer", 12), "HxThird is on your blacklist - kicking.");
                c.waitUntil("the kick of HxThird", mc -> kicks(c).size() == 4, 100);
                c.ctx().waitTicks(100);
                c.check(kicks(c).size() == 4 && kicks(c).get(3).equals("p kick HxThird"), "listed and too slow sent " + kicks(c));
                c.check(said(c, "[Auto Kick] HxThird").isEmpty(), "Auto Kick judged a player already being kicked: " + said(c, "[Auto Kick]"));
            }
            left(c, "HxThird");

            // In a run, and in someone else's party: named, not kicked.
            c.ctx().runOnClient(mc -> Mod.staticCall("secrets.DungeonState", "setRoomSim", true));
            warns(c, "§b[MVP+] HxBad §ejoined the party.", "HxBad is on your blacklist: griefer");
            c.ctx().runOnClient(mc -> Mod.staticCall("secrets.DungeonState", "setRoomSim", false));
            c.ctx().waitTicks(70);
            c.hx().chat("You have joined [MVP+] SomeLeader's party!");
            c.waitUntil("SomeLeader leads", mc -> (Boolean) Mod.staticCall("leapmenu.PartyTracker", "knownNotLeader"), 60);
            warns(c, "§eYou'll be partying with: §a[VIP] HxBad", "HxBad is on your blacklist: griefer");
            warns(c, "§b[MVP+] HxWorse §ejoined the party.", "HxWorse is on your blacklist - not kicked, you are not the party leader.");
            c.ctx().waitTicks(80);
            c.check(kicks(c).size() == 4, "a kick went out in a run or in someone else's party: " + kicks(c));
            c.note("kicks " + kicks(c) + ", " + gap + " ms between the first two; none with the switch off, in a run or while someone else leads");
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall("secrets.DungeonState", "setRoomSim", false));
            forget(c, "HxThird");
            hub(c);
        }
    }

    // ---- 1225-hx-blacklist-list ---------------------------------------------------------------------------------------

    /** Runs a client command and returns the newest chat line. */
    private static String run(Session c, String command) {
        c.ctx().runOnClient(mc -> mc.player.connection.sendCommand(command));
        c.ctx().waitTicks(5);
        return HxTeamLedger1124Cases.chatLines(c).get(0);
    }

    private static void says(Session c, String command, String want) {
        String got = run(c, command);
        c.check(got.equals("[Blacklist] " + want), "/" + command + " said \"" + got + "\", wanted \"[Blacklist] " + want + "\"");
    }

    private static List<String> listed(Session c) {
        return c.onClient(mc -> entries());
    }

    private static void list(Session c) {
        String defaults = c.onClient(mc -> {
            byte[] was = bytes((Path) Mod.call(cfg(), "path"));
            write((Path) Mod.call(cfg(), "path"), null);
            Mod.call(cfg(), "load");
            String fresh = Mod.call(cfg(), "isEnabledRaw") + "/" + Mod.call(cfg(), "on", "sound") + "/" + Mod.call(cfg(), "on", "kickOnJoin");
            write((Path) Mod.call(cfg(), "path"), was);
            Mod.call(cfg(), "load");
            return fresh;
        });
        c.check(defaults.equals("false/false/false"), "a fresh config starts with the feature/Warning Sound/Kick On Join " + defaults);
        try (Settings set = on(c, true, false)) {
            hub(c);
            c.hx().stub(null, "p", "party");
            // Commands.
            says(c, "blacklist", "Usage: /blacklist add NAME [reason], /blacklist remove NAME");
            says(c, "blacklist add HxBad", "HxBad is on your blacklist. Say why with /blacklist add HxBad REASON.");
            says(c, "blacklist add hxbad left at 4/5, twice", "HxBad is on your blacklist: left at 4/5, twice");
            says(c, "blacklist add HxWorse", "HxWorse is on your blacklist. Say why with /blacklist add HxWorse REASON.");
            says(c, "blacklist add not-a-name", "not-a-name is not a player name.");
            says(c, "blacklist add " + self(c), "That is you.");
            c.check(listed(c).equals(List.of("HxBad left at 4/5, twice", "HxWorse")), "after the commands the list is " + listed(c));
            c.ctx().runOnClient(mc -> Mod.call(cfg(), "setEnabled", false));
            says(c, "blacklist add HxOff", "HxOff is on your blacklist. Say why with /blacklist add HxOff REASON. Player Blacklist is off, so nothing warns you yet.");
            c.ctx().runOnClient(mc -> Mod.call(cfg(), "setEnabled", true));
            says(c, "blacklist remove HXOFF", "HXOFF is off your blacklist.");
            says(c, "blacklist remove HxOff", "HxOff is not on your blacklist.");
            assertNoCommand(c, 2, "blacklist", "p kick");

            // The file: names and reasons, read back the same; a broken entry costs only itself, and the file is kept aside.
            byte[] raw = c.onClient(mc -> bytes(file()));
            JsonArray saved = JsonParser.parseString(new String(raw, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("players");
            c.check(saved.size() == 2 && saved.get(0).getAsJsonObject().get("name").getAsString().equals("HxBad")
                    && saved.get(0).getAsJsonObject().get("reason").getAsString().equals("left at 4/5, twice"), "the file holds " + saved);
            List<String> reread = c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                return entries();
            });
            c.check(reread.equals(List.of("HxBad left at 4/5, twice", "HxWorse")), "a config reload read back " + reread);
            c.ctx().runOnClient(mc -> Mod.call(cfg(), "setEnabled", true));
            JsonObject broken = new JsonObject();
            saved.add("text");
            saved.add(JsonParser.parseString("{\"name\":\"bad name!\"}"));
            saved.add(JsonParser.parseString("{\"name\":\"HxThird\",\"uuid\":\"zzz\"}"));
            broken.add("players", saved);
            List<String> kept = c.onClient(mc -> {
                write(file(), broken.toString().getBytes(StandardCharsets.UTF_8));
                Mod.staticCall(LIST, "load");
                return entries();
            });
            c.check(kept.equals(List.of("HxBad left at 4/5, twice", "HxWorse", "HxThird")), "a file with broken entries kept " + kept);

            // Limits: 80 characters of reason, 500 players (read from a file: adding them would look every name up).
            int max = c.onClient(mc -> (Integer) Mod.field(LIST, "MAX"));
            c.ctx().runOnClient(mc -> {
                add("HxLong " + "x".repeat(200));
                JsonObject full = JsonParser.parseString(new String(bytes(file()), StandardCharsets.UTF_8)).getAsJsonObject();
                for (int i = entries().size(); i < max; i++) {
                    full.getAsJsonArray("players").add(JsonParser.parseString("{\"name\":\"HxFill" + i + "\"}"));
                }
                write(file(), full.toString().getBytes(StandardCharsets.UTF_8));
                Mod.staticCall(LIST, "load");
            });
            c.check(listed(c).size() == max && listed(c).get(3).length() == "HxLong ".length() + 80, "the limits: " + listed(c).size()
                    + " players, a reason of " + (listed(c).get(3).length() - 7) + " characters");
            says(c, "blacklist add HxOneMore", "HxOneMore was not added: the list is full (" + max + ").");

            // Where the file belongs: one list for every profile, and not in a bug report.
            String name = c.onClient(mc -> file().getFileName().toString());
            c.check((Boolean) c.onClient(mc -> Mod.staticCall("profiles.ProfileData", "isShared", name)), name + " is not shared by the profiles");
            c.check((Boolean) c.onClient(mc -> Mod.staticCall("bugreport.ReportPrivacy", "leftOut", name)), name + " would go into a bug report");
            c.check(c.onClient(mc -> file().getParent().endsWith(Path.of("skyblock", "blacklist"))), "the list is saved at " + file());

            // Joiner Stats' [Blacklist]: there for a player not listed, gone once they are.
            c.ctx().runOnClient(mc -> take(true, false));
            try (Settings joiner = HxJoinerStats1225Cases.on(c, true, false, "F7")) {
                stats(c, "HxJoin", 48.6, 8.24, null, 0, "s_plus floor_7 4:32");
                String line = joined(c, "HxJoin", join("HxJoin", "Mage", 45));
                c.check(line.endsWith("| F7 4:32 S+ [PV] [Blacklist]"), "the joiner's line read: " + line);
                clickLastButton(c, ">> HxJoin", "[Blacklist]");
                c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
                c.check(listed(c).equals(List.of("HxJoin")), "a click on [Blacklist] left the list as " + listed(c));
                left(c, "HxJoin");
                String again = joined(c, "HxJoin", join("HxJoin", "Mage", 45));
                c.check(again.endsWith("| F7 4:32 S+ [PV]"), "a listed joiner's line read: " + again);
                c.check(warnings(c).get(0).equals("[Blacklist] HxJoin is on your blacklist"), "the listed joiner's warning: " + warnings(c));
            }
            c.note("defaults " + defaults + "; commands, file, broken entries, " + max + " player limit, shared by profiles, left out of reports; [Blacklist] on a joiner's line lists them");
        } finally {
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            forget(c, "HxJoin");
        }
    }
}
