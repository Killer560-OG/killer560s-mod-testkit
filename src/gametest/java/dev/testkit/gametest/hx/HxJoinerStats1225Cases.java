package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.chat.ChatBatchSuite;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Joiner Stats (mod sweepfeat-join-1225): one chat line for each player who joins the dungeon party.
 * <ul>
 *   <li>1225-hx-joinerstats-line: a Party Finder join prints class, Catacombs level, secrets per run, the best time on
 *       the queued floor (S+, then S, then below S, none, no floor known) and the saved runs with them; a real click on
 *       [PV] opens the profile viewer and sends nothing; [Kick] is there only with its switch on and while nobody else
 *       is known to lead, sends nothing by itself, and one real click sends /p kick once.</li>
 *   <li>1225-hx-joinerstats-nostats: a failed lookup reads "no stats" at once and one that never answers after 10 s; old
 *       numbers wait 3 s for their refresh, which is what prints when it lands in time; a lookup asked for again after its
 *       retry time no longer counts as failed.</li>
 *   <li>1225-hx-joinerstats-off: both switches start OFF; OFF, a forged line, the player's own join and a plain party join
 *       outside a dungeon print nothing (the same join with the switch ON does); PV Link on Join gives way only while
 *       Joiner Stats is on.</li>
 * </ul>
 */
final class HxJoinerStats1225Cases {

    static final String JOINER = "joinerstats.JoinerStats";
    static final String AK_CFG = "autokick.AutoKickConfig";
    private static final String API = "partyfinder.PartyFinderStatsApi";
    private static final String QUEUE_CFG = "dungeonqueue.DungeonQueueConfig";
    private static final String UUID_A = "11111111-2222-4333-8444-555555555555";

    private HxJoinerStats1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-joinerstats-line", HxJoinerStats1225Cases::line);
        s.test("1225-hx-joinerstats-nostats", HxJoinerStats1225Cases::noStats);
        s.test("1225-hx-joinerstats-off", HxJoinerStats1225Cases::off);
    }

    // ---- shared with the other party cases of 1225 ------------------------------------------------------------------

    /** Hypixel's own Party Finder join line. */
    static String join(String name, String cls, int level) {
        return "§dParty Finder §f> §b" + name + " §ejoined the dungeon group! (§b" + cls + " Level " + level + "§e)";
    }

    /** A Party Finder lookup answer: {@code times} are "s_plus floor_7 4:32" triples, "M" before the type for Master Mode. */
    @SuppressWarnings("unchecked")
    static void stats(Session c, String name, double cata, double secretsPerRun, Long mageXp, long ageMs, String... times) {
        c.ctx().runOnClient(mc -> {
            JsonObject normal = new JsonObject();
            JsonObject master = new JsonObject();
            for (String t : times) {
                String[] p = t.split(" ");
                JsonObject map = p[0].startsWith("M") ? master : normal;
                String type = p[0].startsWith("M") ? p[0].substring(1) : p[0];
                if (!map.has(type)) {
                    map.add(type, new JsonObject());
                }
                map.getAsJsonObject(type).addProperty(p[1], p[2]);
            }
            JsonObject classXp = new JsonObject();
            if (mageXp != null) {
                classXp.addProperty("mage", mageXp);
            }
            String key = name.toLowerCase(Locale.ROOT);
            try {
                Object st = Mod.cls(API + "$PlayerStats").getDeclaredConstructor(double.class, int.class, double.class,
                        JsonObject.class, JsonObject.class, JsonObject.class, long.class).newInstance(cata, 1000, secretsPerRun,
                        normal, master, classXp, System.currentTimeMillis() - ageMs);
                ((Map<String, Object>) Mod.field(API, "CACHE")).put(key, st);
                ((Map<String, Object>) Mod.field(API, "EXPIRES")).remove(key);
                ((Map<String, Object>) Mod.field(API, "FAILED")).remove(key);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    /** The lookup for {@code name} has failed and is not due again for {@code retryMs} (negative: it is due). */
    @SuppressWarnings("unchecked")
    static void failed(Session c, String name, long retryMs) {
        c.ctx().runOnClient(mc -> ((Map<String, Object>) Mod.field(API, "FAILED"))
                .put(name.toLowerCase(Locale.ROOT), System.currentTimeMillis() + retryMs));
    }

    /** A lookup for {@code name} that stays out: neither path answers it or gives up on it. */
    @SuppressWarnings("unchecked")
    static void hang(Session c, String name) {
        c.ctx().runOnClient(mc -> {
            String key = name.toLowerCase(Locale.ROOT);
            try {
                var made = Mod.cls(API + "$Want").getDeclaredConstructor(String.class, long.class, long.class);
                made.setAccessible(true);
                Object want = made.newInstance(key, System.currentTimeMillis(), 0L);
                setInstanceField(want, "directBusy", true);
                ((Map<String, Object>) Mod.field(API, "FAILED")).remove(key);
                ((Map<String, Object>) Mod.field(API, "WANTS")).put(key, want);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    /** Drops what a case put in for {@code names}, and the party their joins made. */
    @SuppressWarnings("unchecked")
    static void forget(Session c, String... names) {
        c.hx().chat("You left the party.");
        c.ctx().waitTicks(2);
        c.ctx().runOnClient(mc -> {
            for (String n : names) {
                for (String map : new String[]{"CACHE", "EXPIRES", "FAILED", "WANTS"}) {
                    ((Map<String, Object>) Mod.field(API, map)).remove(n.toLowerCase(Locale.ROOT));
                }
            }
        });
    }

    /** Chat lines holding {@code part}, newest first. */
    static List<String> said(Session c, String part) {
        List<String> out = new ArrayList<>();
        for (String s : HxTeamLedger1124Cases.chatLines(c)) {
            if (s.contains(part)) {
                out.add(s);
            }
        }
        return out;
    }

    /** Sends {@code join} and returns the joiner line it makes. */
    static String joined(Session c, String name, String join) {
        int before = said(c, ">> " + name).size();
        c.hx().chat(join);
        c.waitUntil("the line for " + name, mc -> said(c, ">> " + name).size() > before, 300);
        c.ctx().waitTicks(5);
        List<String> now = said(c, ">> " + name);
        c.check(now.size() == before + 1, "one join of " + name + " printed " + (now.size() - before) + " lines: " + now);
        return now.get(0);
    }

    /** Joiner Stats' switches, Auto Kick's fixed floor as the queued one, and no Skyblock Only gate. */
    static Settings on(Session c, boolean enabled, boolean kick, String floor) {
        Object cfg = c.onClient(mc -> Mod.field(JOINER, "CFG"));
        Object ak = c.onClient(mc -> Mod.cfg(AK_CFG));
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        Object viewer = c.onClient(mc -> Mod.cfg("profileviewer.ProfileViewerConfig"));
        boolean viewing = c.onClient(mc -> (Boolean) Mod.call(viewer, "isEnabled"));
        Object source = c.onClient(mc -> Mod.call(ak, "getFloorSource"));
        Object queue = c.onClient(mc -> Mod.call(ak, "getQueueFloor"));
        return new Settings(c).custom(() -> {
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            Mod.call(viewer, "setEnabled", true); // [PV] is only offered while /pv is ours
            Mod.staticCall("profileviewer.ProfileViewerFeature", "syncCommand");
            Mod.call(cfg, "setEnabled", enabled);
            Mod.call(cfg, "set", "kickButton", kick);
            floor(floor);
        }, () -> {
            Mod.call(cfg, "load");
            Mod.call(ak, "setFloorSource", source);
            Mod.call(ak, "setQueueFloor", queue);
            Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
            Mod.call(viewer, "setEnabled", viewing);
            Mod.staticCall("profileviewer.ProfileViewerFeature", "syncCommand");
        });
    }

    /** The queued floor as Auto Kick knows it; null: none known. */
    static void floor(String floor) {
        Object ak = Mod.cfg(AK_CFG);
        Mod.call(ak, "setFloorSource", Mod.enumValue(AK_CFG + "$FloorSource", floor == null ? "LAST_RUN" : "FIXED"));
        if (floor == null) {
            Mod.setField("autokick.AutoKickFeature", "lastRunFloor", null);
        } else {
            Mod.call(ak, "setQueueFloor", Mod.enumValue(AK_CFG + "$Floor", floor));
        }
    }

    /** One left click on the last button of the newest line holding {@code marker}. */
    static void clickLastButton(Session c, String marker, String button) {
        ChatBatchSuite.openChat(c);
        List<ChatBatchSuite.Row> rows = ChatBatchSuite.rows(c, marker);
        ChatBatchSuite.Row last = rows.get(rows.size() - 1);
        c.check(last.line().endsWith(button), "premise: the line's last row ends with " + button + ": \"" + last.line() + "\"");
        ChatBatchSuite.click(c, last.xPastText() - 10, last.y(), 0, 0);
        c.ctx().waitTicks(10);
    }

    // ---- 1225-hx-joinerstats-line -------------------------------------------------------------------------------------

    private static void line(Session c) throws Exception {
        try (Settings set = on(c, true, false, "F7")) {
            hub(c);
            c.hx().stub(null, "p");
            List<Object> with = List.of(HxTeamLedger1124Cases.member(UUID_A, "HxJoin", List.of("was killed by Goldor's lasers")));
            List<Object> runs = List.of(HxTeamLedger1124Cases.run("F7", "5m 0s", 300000L, with),
                    HxTeamLedger1124Cases.run("F7", "6m 0s", 360000L, with));
            c.ctx().runOnClient(mc -> Mod.staticCall("runsummary.RunHistoryStore", "setRunsForTest", runs));

            stats(c, "HxJoin", 48.6, 8.24, null, 0, "s_plus floor_7 4:32", "s floor_7 4:10");
            String got = joined(c, "HxJoin", join("HxJoin", "Mage", 45));
            c.check(got.equals(">> HxJoin Mage 45 | Cata 48 | 8.2 secrets/run | F7 4:32 S+ | 2 runs with you [PV]"),
                    "the line read: " + got);

            // S when there is no S+; the class past 50 from its XP; no saved run together.
            stats(c, "HxOver", 53.1, 10, 1_000_000_000L, 0, "s floor_7 5:01");
            String over = joined(c, "HxOver", join("HxOver", "Mage", 50));
            c.check(over.equals(">> HxOver Mage 52 | Cata 53 | 10.0 secrets/run | F7 5:01 S [PV]"), "the S line read: " + over);

            c.ctx().runOnClient(mc -> floor("M7"));
            stats(c, "HxLow", 40, 3.96, null, 0, "Many floor_7 9:59", "s_plus floor_7 4:32");
            String low = joined(c, "HxLow", join("HxLow", "Tank", 30));
            c.check(low.equals(">> HxLow Tank 30 | Cata 40 | 4.0 secrets/run | M7 9:59 (no S) [PV]"), "the below-S line read: " + low);
            stats(c, "HxNever", 24, 0, null, 0, "s_plus floor_7 4:32");
            String never = joined(c, "HxNever", join("HxNever", "Archer", 21));
            c.check(never.equals(">> HxNever Archer 21 | Cata 24 | 0.0 secrets/run | no M7 PB [PV]"), "the no-clear line read: " + never);
            c.ctx().runOnClient(mc -> floor(null));
            String noFloor = joined(c, "HxNever", join("HxNever", "Archer", 21));
            c.check(noFloor.equals(">> HxNever Archer 21 | Cata 24 | 0.0 secrets/run [PV]"), "the line with no floor known read: " + noFloor);
            c.ctx().runOnClient(mc -> floor("F7"));

            // [PV]: a real click opens the viewer; the server hears nothing.
            clickLastButton(c, ">> HxNever", "[PV]");
            String screen = c.onClient(mc -> McCompat.screen(mc) == null ? "none" : McCompat.screen(mc).getClass().getName());
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            c.check(screen.contains(".profileviewer."), "a click on [PV] opened " + screen);
            assertNoCommand(c, 5, "p kick", "pv");

            // [Kick]: only with its switch, nothing by itself, one click one command.
            c.ctx().runOnClient(mc -> Mod.call(Mod.field(JOINER, "CFG"), "set", "kickButton", true));
            String kick = joined(c, "HxOver", join("HxOver", "Mage", 50));
            c.check(kick.endsWith(" [PV] [Kick]"), "with Kick Button ON the line read: " + kick);
            assertNoCommand(c, 40, "p kick");
            clickLastButton(c, ">> HxOver", "[Kick]");
            c.check(commandsStarting(c, "p kick").equals(List.of("p kick HxOver")), "a click on [Kick] sent " + c.commands());
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));

            // Someone else leads: no [Kick].
            c.hx().chat("You have joined [MVP+] SomeLeader's party!");
            c.waitUntil("SomeLeader leads", mc -> (Boolean) Mod.staticCall("leapmenu.PartyTracker", "knownNotLeader"), 60);
            String member = joined(c, "HxOver", join("HxOver", "Mage", 50));
            c.check(member.endsWith(" [PV]"), "in someone else's party the line read: " + member);
            c.note(got + " // " + over + " // " + low + " // " + never + " // " + noFloor + "; [PV] opened " + screen
                    + "; [Kick] sent /p kick HxOver once, on the click");
        } finally {
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.staticCall("runsummary.RunHistoryStore", "clear");
            });
            forget(c, "HxJoin", "HxOver", "HxLow", "HxNever");
            hub(c);
        }
    }

    // ---- 1225-hx-joinerstats-nostats ----------------------------------------------------------------------------------

    private static void noStats(Session c) {
        try (Settings set = on(c, true, false, "F7")) {
            hub(c);
            failed(c, "HxNone", 600_000);
            long t0 = System.nanoTime();
            String none = joined(c, "HxNone", join("HxNone", "Healer", 30));
            long ms = (System.nanoTime() - t0) / 1_000_000;
            c.check(none.equals(">> HxNone Healer 30 | no stats [PV]"), "a failed lookup's line read: " + none);

            // Two hours old while the refresh stays out: the old numbers, after the wait.
            stats(c, "HxOld", 44, 7, null, 2 * 3_600_000L, "s_plus floor_7 5:20");
            hang(c, "HxOld");
            t0 = System.nanoTime();
            String old = joined(c, "HxOld", join("HxOld", "Berserk", 41));
            long oldMs = (System.nanoTime() - t0) / 1_000_000;
            c.check(old.equals(">> HxOld Berserk 41 | Cata 44 | 7.0 secrets/run | F7 5:20 S+ [PV]"), "the old numbers' line read: " + old);
            c.check(oldMs >= 2_800, "old numbers printed after " + oldMs + " ms, with no wait for the refresh");

            // The refresh lands inside that wait: its numbers print, once, and at once.
            stats(c, "HxFresh", 44, 7, null, 2 * 3_600_000L, "s_plus floor_7 5:20");
            hang(c, "HxFresh");
            c.hx().chat(join("HxFresh", "Berserk", 41));
            c.ctx().waitTicks(20);
            c.check(said(c, ">> HxFresh").isEmpty(), "old numbers printed while their refresh was out: " + said(c, ">> HxFresh"));
            stats(c, "HxFresh", 46, 9.5, null, 0, "s_plus floor_7 4:58");
            c.waitUntil("the refreshed numbers' line", mc -> !said(c, ">> HxFresh").isEmpty(), 30);
            c.ctx().waitTicks(80);
            List<String> fresh = said(c, ">> HxFresh");
            c.check(fresh.equals(List.of(">> HxFresh Berserk 41 | Cata 46 | 9.5 secrets/run | F7 4:58 S+ [PV]")),
                    "the refreshed line(s) read: " + fresh);

            // Nothing known and no answer at all: "no stats", after 10 s.
            hang(c, "HxQuiet");
            t0 = System.nanoTime();
            String quiet = joined(c, "HxQuiet", join("HxQuiet", "Archer", 33));
            long quietMs = (System.nanoTime() - t0) / 1_000_000;
            c.check(quiet.equals(">> HxQuiet Archer 33 | no stats [PV]"), "the unanswered lookup's line read: " + quiet);
            c.check(quietMs >= 9_500, "\"no stats\" printed after " + quietMs + " ms while the lookup was still out");

            // Failed long ago: asking again starts over instead of standing as failed (the lock keeps the worker out).
            failed(c, "HxAgain", -1000);
            boolean stillFailed = c.onClient(mc -> {
                synchronized (Mod.field(API, "DIRECT_LOCK")) {
                    Mod.staticCall(API, "request", List.of("HxAgain"));
                    return (Boolean) Mod.staticCall(API, "hasFailed", "HxAgain");
                }
            });
            c.check(!stillFailed, "a lookup asked for again after its retry time still counts as failed");
            c.note(none + " after " + ms + " ms // " + old + " after " + oldMs + " ms // " + fresh.get(0) + " // " + quiet
                    + " after " + quietMs + " ms");
        } finally {
            forget(c, "HxNone", "HxOld", "HxFresh", "HxQuiet", "HxAgain");
        }
    }

    // ---- 1225-hx-joinerstats-off --------------------------------------------------------------------------------------

    private static void off(Session c) {
        Object cfg = c.onClient(mc -> Mod.field(JOINER, "CFG"));
        String defaults = c.onClient(mc -> {
            try {
                java.nio.file.Files.deleteIfExists((java.nio.file.Path) Mod.call(cfg, "path"));
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            Mod.call(cfg, "load");
            return Mod.call(cfg, "isEnabledRaw") + "/" + Mod.call(cfg, "on", "kickButton");
        });
        c.check(defaults.equals("false/false"), "a fresh config starts with Joiner Stats/Kick Button " + defaults);
        String real = join("HxJoin", "Mage", 45);
        try (Settings set = on(c, true, true, "F7").with(QUEUE_CFG, "PvLinkOnJoin", true)) {
            hub(c);
            c.ctx().runOnClient(mc -> Mod.staticCall("autokick.QueuedFloorDetector", "reset"));
            stats(c, "HxJoin", 48.6, 8.24, null, 0, "s_plus floor_7 4:32");
            int pv = said(c, "click to open their profile").size();
            joined(c, "HxJoin", real); // the acting proof for every silence below
            c.check(said(c, "click to open their profile").size() == pv, "PV Link on Join printed its own line beside Joiner Stats");

            String me = self(c);
            int before = said(c, ">> ").size();
            for (String line : new String[]{"§7[VIP] HxEvil§f: Party Finder > HxJoin joined the dungeon group! (Mage Level 45)",
                    "§9Party §8> §b[MVP+] HxEvil§f: Party Finder > HxJoin joined the dungeon group! (Mage Level 45)",
                    "Party Finder > HxJoin joined the dungeon group! (Mage Level 45) extra", join(me, "Mage", 45),
                    "§b[MVP+] HxJoin §ejoined the party."}) {
                c.hx().chat(line);
                c.ctx().waitTicks(8);
            }
            c.ctx().waitTicks(30);
            List<String> now = said(c, ">> ");
            c.check(now.size() == before, "a line that is no join of another player printed " + now.subList(0, now.size() - before));

            // The same plain party join counts in a dungeon, with no class to show.
            c.ctx().runOnClient(mc -> Mod.staticCall("secrets.DungeonState", "setRoomSim", true));
            String party = joined(c, "HxJoin", "§b[MVP+] HxJoin §ejoined the party.");
            c.ctx().runOnClient(mc -> Mod.staticCall("secrets.DungeonState", "setRoomSim", false));
            c.check(party.startsWith(">> HxJoin | Cata 48 | "), "the plain party join's line read: " + party);

            c.ctx().runOnClient(mc -> Mod.call(cfg, "setEnabled", false));
            int off = said(c, ">> HxJoin").size();
            c.hx().chat(real);
            c.waitUntil("PV Link on Join's own line with Joiner Stats OFF",
                    mc -> said(c, "click to open their profile").size() == pv + 1, 60);
            c.ctx().waitTicks(40);
            c.check(said(c, ">> HxJoin").size() == off, "Joiner Stats OFF printed " + said(c, ">> HxJoin").get(0));
            assertNoCommand(c, 1, "p kick");
            c.note("defaults " + defaults + "; forged x3, own join and a party join in the hub printed nothing; in a dungeon: " + party
                    + "; OFF printed only the PV link");
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall("secrets.DungeonState", "setRoomSim", false));
            forget(c, "HxJoin");
        }
    }
}
