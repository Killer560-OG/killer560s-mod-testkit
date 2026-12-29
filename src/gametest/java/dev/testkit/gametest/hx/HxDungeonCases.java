package dev.testkit.gametest.hx;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dev.testkit.gametest.Fixtures;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Dungeon chat/HUD cases, 101-119. Mod source references are to killer560s-mod at f40ec89 (paths under
 * src/main/java/com/killer560/hub/). Each case states its premise, makes the mod act, and reads the mod's own state
 * (or the command the server received) back; a forged/hostile variant shows the same parser refusing what another
 * player could type.
 */
final class HxDungeonCases {

    private HxDungeonCases() {
    }

    static void register(Session s) {
        templates(s);
        dungeonState(s);
        skyblockGate(s);
        scoreCalc(s);
        dungeonInfo(s);
        runStats(s);
        runSummary(s);
        runSummaryStartSwap(s);
        runSummaryPb(s);
        runSummaryStart(s);
        shareSite(s);
        shareSiteNotice(s);
        s.test("1228-hx-board-waits", dev.testkit.gametest.logic.ModBoardsCases::waits);
        rngMeter(s);
        blessings(s);
        classColors(s);
        dungeonQueue(s);
        dungeonQueueNotCreator(s);
        autoKick(s);
        doorKeys(s);
        architect(s);
        autoGfsUnknown(s);
        s.test("1223-hx-gfs-second-item", HxDungeonCases::gfsSecond); // registers /gfs: after the case that needs none
        quiz(s);
        liveMap(s);
        mapShare(s);
        interop(s);
        teammates(s);
    }

    // ---- 101 templates -------------------------------------------------------------------------------------

    private static void templates(Session s) {
        s.test("101-hx-templates", c -> {
            // The rendered templates must be exactly the fixtures WP5 checks against the mod's patterns.
            JsonObject sb = c.hx().call("surface.sidebar", Hx.args("template", "dungeon", "floor", "F7")).getAsJsonObject();
            JsonObject want = fx(c, "sidebar.dungeon-f7").payload().getAsJsonObject();
            c.check(sb.equals(want), "surface.sidebar dungeon != fixture sidebar.dungeon-f7:\n  " + sb + "\n  " + want);
            JsonObject q = c.hx().call("surface.sidebar", Hx.args("template", "queue", "floor", "F7")).getAsJsonObject();
            c.check(q.equals(fx(c, "sidebar.queue-f7").payload().getAsJsonObject()), "queue template drifted: " + q);
            JsonObject hub = c.hx().call("surface.sidebar", Hx.args("template", "hub")).getAsJsonObject();
            c.check(hub.equals(fx(c, "sidebar.hub").payload().getAsJsonObject()), "hub template drifted: " + hub);
            JsonObject ch = c.hx().call("surface.sidebar", Hx.args("template", "crystal_hollows")).getAsJsonObject();
            c.check(ch.equals(fx(c, "sidebar.crystal-hollows").payload().getAsJsonObject()), "CH template drifted: " + ch);
            JsonObject tab = c.hx().call("surface.tab", Hx.args("template", "dungeon",
                    "players", List.of(player("HxMateA", "Mage", null),
                            Map.of("name", "HxMateB", "cls", "Berserk", "level", "XL", "lvl", 38, "rank", "[MVP+]")),
                    "secrets", 12, "secretsPercent", "34.5", "crypts", 5, "rooms", 9, "deaths", 1,
                    "puzzles", List.of(Map.of("name", "Three Weirdos", "state", "§r§a✔"), Map.of("name", "Quiz", "state", "§r§c✖"))))
                    .getAsJsonObject();
            List<String> shown = new ArrayList<>();
            for (JsonElement e : tab.getAsJsonArray("entries")) {
                String t = e.getAsJsonObject().get("text").getAsString();
                if (!t.isEmpty()) {
                    shown.add(t);
                }
            }
            List<String> expected = new ArrayList<>();
            fx(c, "tab.dungeon-run").payload().getAsJsonObject().getAsJsonArray("entries").forEach(e -> expected.add(e.getAsString()));
            c.check(shown.equals(expected), "surface.tab dungeon != fixture tab.dungeon-run:\n  " + shown + "\n  " + expected);
            c.check(tab.getAsJsonArray("entries").size() == 40, "two 20-row columns expected, got "
                    + tab.getAsJsonArray("entries").size());
            // And applied: the mod reads them.
            dungeon(c, "secrets", 12, "crypts", 5);
            String ch2 = c.onClient(mc -> String.valueOf(Mod.staticCall("pathfinding.IslandDetector", "graphIsland")));
            c.note("templates == fixtures; applied: floor F7, PartyTracker mates, IslandDetector.graphIsland()=" + ch2);
        });
    }

    // ---- 102 secrets/DungeonState -----------------------------------------------------------------------

    private static void dungeonState(Session s) {
        s.test("102-hx-dungeonstate-boss-and-queue", c -> {
            dungeon(c);
            c.check(!(Boolean) c.onClient(mc -> Mod.staticCall("secrets.DungeonState", "isBossPhaseActive")),
                    "premise: boss phase already active");
            send(c, "hostile.allchat-maxor");
            c.ctx().waitTicks(10);
            c.check(!(Boolean) c.onClient(mc -> Mod.staticCall("secrets.DungeonState", "isBossPhaseActive")),
                    "a FORGED all-chat Maxor line started the boss phase");
            send(c, "chat.boss-maxor-start");
            c.waitUntil("DungeonState.isBossPhaseActive() after Maxor's real line",
                    mc -> (Boolean) Mod.staticCall("secrets.DungeonState", "isBossPhaseActive"), 60);
            // Queue sidebar: floor goes null (DungeonState :214) and with it the boss phase.
            sidebar(c, "template", "queue", "floor", "F7");
            c.waitUntil("floor null on a Queue sidebar", mc -> Mod.staticCall("secrets.DungeonState", "getFloor") == null, 60);
            c.waitUntil("boss phase off after leaving F7",
                    mc -> !(Boolean) Mod.staticCall("secrets.DungeonState", "isBossPhaseActive"), 60);
            sidebar(c, "template", "dungeon", "floor", "F7", "room", "Hx Room");
            c.waitUntil("floor F7 again", mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 60);
            String room = c.onClient(mc -> (String) Mod.staticCall("secrets.DungeonState", "sidebarRoomName"));
            c.check("Hx Room".equals(room), "sidebarRoomName() = " + room);
            c.note("forged Maxor ignored; real Maxor -> boss phase; Queue sidebar -> floor null + boss off; Room: line -> " + room);
        });
    }

    // ---- 103 util/SkyblockGate ----------------------------------------------------------------------------------

    private static void skyblockGate(Session s) {
        s.test("103-hx-skyblockgate", c -> {
            boolean was = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
            try {
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", true));
                sidebar(c, "template", "hub");
                c.waitUntil("SkyblockGate.isOnSkyblock() on a SKYBLOCK sidebar",
                        mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 40);
                c.check(c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "allows")), "allows() false on Skyblock");
                // Not Skyblock: a lobby whose title lacks SKYBLOCK (the gate's only test, SkyblockGate :96-97).
                sidebar(c, "template", "hub", "title", "§e§lBED WARS");
                c.waitUntil("isOnSkyblock() false on a non-Skyblock sidebar",
                        mc -> !(Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 40);
                c.check(!c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "allows")),
                        "allows() true off Skyblock with Skyblock Only on");
                // Spaces and color codes inside the title still count (stripped, de-spaced).
                sidebar(c, "template", "hub", "title", "§e§lSKY §6BLOCK");
                c.waitUntil("isOnSkyblock() with 'SKY BLOCK' title",
                        mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 40);
                c.note("SKYBLOCK -> on; BED WARS -> off and allows() false; 'SKY §6BLOCK' -> on");
            } finally {
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", was));
                sidebar(c, "template", "hub");
            }
        });
    }

    // ---- 104 scorecalc ------------------------------------------------------------------------------------

    private static void scoreCalc(Session s) {
        s.test("104-hx-scorecalc", c -> {
            try (Settings set = new Settings(c).with("scorecalc.ScoreCalculatorConfig", "Enabled", true)
                    .with("scorecalc.ScoreCalculatorConfig", "PrinceAlertEnabled", false)) {
                dungeon(c, "secrets", 12, "secretsPercent", "34.5", "crypts", 5, "rooms", 9, "deaths", 1);
                c.waitUntil("ScoreCalculatorFeature.getCrypts() == 5 from the tab list",
                        mc -> ((Number) Mod.staticCall("scorecalc.ScoreCalculatorFeature", "getCrypts")).intValue() == 5, 100);
                Object result = c.onClient(mc -> Mod.staticCall("scorecalc.ScoreCalculatorFeature", "currentResult"));
                c.check(result != null, "no score result after the tab list was read");
                // Prince: forged all-chat first (the flag latches for the run), then the real server line.
                run(c, () -> Mod.setField("scorecalc.ScoreCalculatorFeature", "princeKilled", false));
                send(c, "hostile.allchat-prince");
                c.ctx().waitTicks(10);
                c.check(!c.onClient(mc -> (Boolean) Mod.staticCall("scorecalc.ScoreCalculatorFeature", "isPrinceKilled")),
                        "a forged all-chat 'A Prince falls' marked the prince killed");
                send(c, "chat.prince-killed");
                c.waitUntil("isPrinceKilled() after the real bonus line",
                        mc -> (Boolean) Mod.staticCall("scorecalc.ScoreCalculatorFeature", "isPrinceKilled"), 40);
                c.note("crypts 5 from tab, result " + result + "; forged prince ignored, real prince counted");
            }
        });
    }

    // ---- 105 dungeoninfo ------------------------------------------------------------------------------------

    private static void dungeonInfo(Session s) {
        s.test("105-hx-dungeoninfo", c -> {
            dungeon(c, "secrets", 12);
            c.waitUntil("DungeonInfoFeature.lastSecretsCount == 12",
                    mc -> ((Number) Mod.field("dungeoninfo.DungeonInfoFeature", "lastSecretsCount")).intValue() == 12, 60);
            // Hostile tab: an 11-digit count. Before a0fe2a2 this threw every tick until FeatureGuard turned the
            // feature off; Session's Mod.assertHealthy fails the case on any FeatureGuard disable or ERROR line.
            Fixtures.Fixture hostile = fx(c, "hostile.tab-secrets-overflow");
            send(c, hostile);
            c.ctx().waitTicks(40);
            int after = c.onClient(mc -> ((Number) Mod.field("dungeoninfo.DungeonInfoFeature", "lastSecretsCount")).intValue());
            c.check(after == 12, "an 11-digit Secrets Found changed the count to " + after);
            c.note("tab 12 -> lastSecretsCount 12; 11-digit line ignored for 40 ticks, still " + after);
        });
    }

    // ---- 106 runstats -------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void runStats(Session s) {
        s.test("106-hx-runstats", c -> {
            try (Settings set = new Settings(c).with("runstats.RunStatsConfig", "Enabled", true)
                    .with("runstats.RunStatsConfig", "AutoShowExtraStats", true)
                    .with("runstats.RunStatsConfig", "AnnounceToParty", false)) {
                dungeon(c);
                run(c, () -> Mod.staticCall("runstats.RunStatsTracker", "resetRun"));
                run(c, () -> Mod.setField("runstats.RunStatsFeature", "summarisedThisRun", false));
                send(c, "hostile.allchat-death");
                send(c, "hostile.allchat-extra-stats");
                c.ctx().waitTicks(10);
                Map<String, ?> deaths = c.onClient(mc -> (Map<String, ?>) Mod.field("runstats.RunStatsTracker", "DEATHS"));
                c.check(deaths.isEmpty(), "a forged all-chat death line was counted: " + deaths);
                assertNoCommand(c, 5, "showextrastats");
                send(c, "chat.death-teammate");
                c.waitUntil("RunStatsTracker.DEATHS has hxmatea",
                        mc -> ((Map<String, ?>) Mod.field("runstats.RunStatsTracker", "DEATHS")).containsKey("hxmatea"), 40);
                send(c, "chat.extra-stats");
                String cmd = awaitCommand(c, "showextrastats", 60);
                c.note("forged death + EXTRA STATS ignored; real death counted; real EXTRA STATS -> /" + cmd);
                c.ctx().waitTicks(5);
                run(c, () -> Mod.setField("runstats.RunStatsFeature", "pendingTicks", -1));
            }
        });
        s.test("1108-hx-runstats-secrets", c -> {
            try (Settings set = new Settings(c).with("runstats.RunStatsConfig", "Enabled", true)
                    .with("runstats.RunStatsConfig", "FetchSecrets", true)) {
                dungeon(c);
                run(c, () -> Mod.staticCall("runstats.RunStatsTracker", "resetRun"));
                run(c, () -> Mod.setField("runstats.RunStatsFeature", "summarisedThisRun", true));
                Object sr = c.onClient(mc -> Mod.staticCall("runstats.RunStatsTracker", "secretRun"));
                c.check(((Number) c.onClient(mc -> Mod.call(sr, "own"))).intValue() == -1, "premise: an own count before the Stats block");
                send(c, "chat.own-secrets-found");
                c.waitUntil("the Stats block's Secrets Found (8) is the player's own count",
                        mc -> ((Number) Mod.call(sr, "own")).intValue() == 8, 40);
                List<?> rows = c.onClient(mc -> (List<?>) Mod.staticCall("runstats.RunStatsTracker", "buildRows", mc));
                int secrets = ((Number) Mod.call(rows.get(0), "secrets")).intValue();
                c.check(secrets == 8, "the player's row read " + secrets + " secrets, expected the exact 8 from the Stats block");
                c.note("Stats block 'Secrets Found: 8' -> own count 8, row secrets " + secrets + " (no API read)");
            }
        });
        s.test("1212-hx-runstats-shared-secrets", HxDungeonCases::sharedSecrets);
    }

    // ---- 1212 shared secret counts (runstats-share-1212) ---------------------------------------------------------

    private static final String PLAYER_SECRETS = "dg.v1.playerSecrets";

    private static JsonObject secretsPayload(int n) {
        JsonObject o = new JsonObject();
        o.addProperty("secrets", n);
        return o;
    }

    /** That player's count in Party Interop, or -1. */
    private static int sharedCount(String name) {
        Object fact = Mod.staticCall("interop.PartyInteropState", "playerSecrets", name);
        return fact == null ? -1 : ((Number) Mod.call(fact, "value")).intValue();
    }

    /**
     * 1212-hx-runstats-shared-secrets: each mod user sends only its own Stats block count to the party room, a teammate's
     * count lands in Party Interop and Run Stats shows it exact with the API off; the last teammate is the team total minus
     * the rest. A sender not on the team, a malformed count and anything with Use Mod Relay off are dropped.
     */
    private static void sharedSecrets(Session c) throws Exception {
        FakeRelay fake = null;
        try (Settings set = new Settings(c).with("runstats.RunStatsConfig", "Enabled", true)
                .with("runstats.RunStatsConfig", "FetchSecrets", false)
                .with("interop.InteropConfig", "Enabled", true).with("interop.InteropConfig", "RelayData", true)
                .with("interop.InteropConfig", "SelfDerivation", true)
                .with("partydata.PartyDataConfig", "ShareEnabled", true)) {
            dungeon(c);
            run(c, () -> Mod.staticCall("runstats.RunStatsTracker", "resetRun"));
            run(c, () -> Mod.setField("runstats.RunStatsFeature", "summarisedThisRun", true));
            run(c, () -> Mod.staticCall("interop.PartyInteropState", "reset"));
            c.waitUntil("ModChatFeature to want this party's relay room", mc -> FakeRelay.wantedRoom().startsWith("party:"), 200);
            fake = FakeRelay.install(List.of(self(c), "HxMateA", "HxMateB"));
            final FakeRelay room = fake;
            c.waitUntil("a party relay room", mc -> (Boolean) Mod.staticCall("relay.RelayClient", "isConnected")
                    && String.valueOf(Mod.staticCall("relay.RelayClient", "room")).startsWith("party:"), 40);
            c.check(fake.sentData(PLAYER_SECRETS).isEmpty(), "premise: a secret count went out before the Stats block");

            send(c, "chat.own-secrets-found");
            c.waitUntil("this client to send its own count 8 as dg.v1.playerSecrets",
                    mc -> room.sentData(PLAYER_SECRETS).contains(secretsPayload(8)), 100);
            List<JsonObject> wire = fake.sentData(PLAYER_SECRETS);
            for (JsonObject v : wire) {
                c.check(v.keySet().equals(java.util.Set.of("secrets")), "a dg.v1.playerSecrets payload carries more than the count: " + v);
            }

            fake.deliver("HxMateA", PLAYER_SECRETS, secretsPayload(4));
            fake.deliver("Intruder_Z", PLAYER_SECRETS, secretsPayload(3));
            fake.deliver("HxMateB", PLAYER_SECRETS, secretsPayload(-1));
            c.waitUntil("HxMateA's shared count in Party Interop", mc -> sharedCount("HxMateA") == 4, 60);
            c.ctx().waitTicks(5);
            c.check(c.onClient(mc -> sharedCount("Intruder_Z")) == -1, "a count from Intruder_Z (not on the team) was taken");
            c.check(c.onClient(mc -> sharedCount("HxMateB")) == -1, "a malformed count (-1) from HxMateB was taken");

            List<?> rows = c.onClient(mc -> {
                Mod.staticCall("runstats.RunStatsTracker", "endRun", mc, 15);
                return (List<?>) Mod.staticCall("runstats.RunStatsTracker", "buildRows", mc);
            });
            Map<String, Integer> got = new java.util.LinkedHashMap<>();
            for (Object row : rows) {
                got.put(String.valueOf(Mod.call(row, "name")), ((Number) Mod.call(row, "secrets")).intValue());
            }
            String me = self(c);
            c.check(Integer.valueOf(8).equals(got.get(me)), "own row is not the Stats block's 8: " + got);
            c.check(Integer.valueOf(4).equals(got.get("HxMateA")), "HxMateA's row is not the shared 4: " + got);
            c.check(Integer.valueOf(3).equals(got.get("HxMateB")), "HxMateB's row is not team 15 - 8 - 4 = 3: " + got);

            run(c, () -> Mod.call(Mod.staticCall("interop.InteropConfig", "getInstance"), "setRelayData", false));
            fake.deliver("HxMateB", PLAYER_SECRETS, secretsPayload(5));
            c.ctx().waitTicks(10);
            c.check(c.onClient(mc -> sharedCount("HxMateB")) == -1, "HxMateB's count was taken with Use Mod Relay off");
            c.note("sent " + wire + "; rows " + got + " (API off); intruder, malformed and relay-off counts dropped");
        } finally {
            if (fake != null) {
                fake.close();
            }
        }
    }

    // ---- 107 runsummary -----------------------------------------------------------------------------------

    private static void runSummary(Session s) {
        s.test("107-hx-runsummary", c -> {
            try (Settings set = new Settings(c).with("runsummary.RunSummaryConfig", "Enabled", true)) {
                dungeon(c);
                run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
                c.check(!c.onClient(mc -> (Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun")),
                        "premise: a run is already tracked");
                send(c, "hostile.allchat-run-start");
                c.ctx().waitTicks(10);
                c.check(!c.onClient(mc -> (Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun")),
                        "a forged all-chat 'Starting in 1 second.' started a run");
                send(c, "chat.run-start");
                c.waitUntil("RunSummaryFeature.isTrackingRun()",
                        mc -> (Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun"), 40);
                send(c, "chat.team-score");
                c.waitUntil("hypixelScore == 300",
                        mc -> ((Number) Mod.field("runsummary.RunSummaryFeature", "hypixelScore")).intValue() == 300, 40);
                String rank = c.onClient(mc -> (String) Mod.field("runsummary.RunSummaryFeature", "hypixelRank"));
                c.check("S+".equals(rank), "hypixelRank " + rank);
                // Overflowing score: must not throw out of the listener (assertHealthy) nor keep a bogus number.
                send(c, "hostile.party-team-score-overflow");
                c.ctx().waitTicks(10);
                int after = c.onClient(mc -> ((Number) Mod.field("runsummary.RunSummaryFeature", "hypixelScore")).intValue());
                c.note("forged start ignored; real start tracked; Team Score 300 (S+) read; 20-digit score -> " + after);
                run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
                run(c, () -> Mod.setField("runsummary.RunSummaryFeature", "finishDelayTicks", -1));
            }
        });
    }

    /** runb-unstored-1204: the world swap / DungeonRun generation bump that lands right after "Starting in 1 second." must not discard the run. */
    private static void runSummaryStartSwap(Session s) {
        s.test("1204-hx-runsummary-start-swap", c -> {
            try (Settings set = new Settings(c).with("runsummary.RunSummaryConfig", "Enabled", true)) {
                dungeon(c);
                run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
                send(c, "chat.run-start");
                c.waitUntil("a run is tracked", mc -> (Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun"), 40);
                int gen = c.onClient(mc -> ((Number) Mod.staticCall("secrets.DungeonRun", "generation")).intValue());
                run(c, () -> Mod.setField("secrets.DungeonRun", "generation", gen + 1));
                c.ctx().waitTicks(10);
                c.check(c.onClient(mc -> (Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun")),
                        "the run was discarded by the world swap right after its start line");
                c.note("run kept across a generation bump " + 0 + " s after its start");
                run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
                run(c, () -> Mod.setField("runsummary.RunSummaryFeature", "finishDelayTicks", -1));
            }
        });
    }

    // ---- 1119 Share To Website (mod sharesite-1119) --------------------------------------------------------

    private static final String SHARE = dev.testkit.gametest.logic.ShareSiteCases.FEATURE;

    /** One run through the real chat path with Run Summary OFF and sharing ON: Defeated, EXTRA STATS, the Stats block's
     *  own "Secrets Found: 8" and the Team Score; the run is moved back 5 minutes so it is long enough to count. */
    private static void shareRun(Session c, boolean sharing) {
        run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
        send(c, "chat.run-start");
        if (sharing) {
            c.waitUntil("a run is tracked with only sharing on",
                    mc -> (Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun"), 40);
        } else {
            c.ctx().waitTicks(10); // both OFF: nothing should track (checked after the run)
        }
        run(c, () -> Mod.setField("runsummary.RunSummaryFeature", "runStartMs", System.currentTimeMillis() - 300_000L));
        run(c, () -> Mod.staticCall("splittimers.TerminalTimersFeature", "onTerminalClosed", "Panes", 4.25));
        c.hx().chat(c.onClient(mc -> mc.player.getName().getString()) + " activated a terminal! (1/7)");
        c.ctx().waitTicks(5);
        c.hx().chat("                  ☠ Defeated Necron in 05m 00s");
        send(c, "chat.extra-stats");
        send(c, "chat.own-secrets-found");
        c.hx().chat("             Team Score: 300 (S+)");
    }

    private static void shareSite(Session s) {
        s.test("1119-hx-sharesite-run", c -> {
            int stored = c.onClient(mc -> ((Number) Mod.staticCall(PB_STORE, "size")).intValue());
            try (Settings set = new Settings(c).with("runsummary.RunSummaryConfig", "Enabled", false);
                 dev.testkit.gametest.logic.ShareSiteCases.Stub stub = new dev.testkit.gametest.logic.ShareSiteCases.Stub()) {
                run(c, () -> Mod.staticCall(SHARE, "setEnabled", true));
                run(c, () -> Mod.staticCall(SHARE, "boardsAnyHostForTest", true));
                dungeon(c);
                c.waitUntil("no delete waiting", mc -> !dev.testkit.gametest.logic.ShareSiteCases.pendingDelete(), 100);
                stub.calls.clear();
                stub.bodies.clear();
                shareRun(c, true);
                c.waitUntil("POST /site/stats reached the relay", mc -> stub.count("POST /site/stats Bearer "
                        + dev.testkit.gametest.logic.ShareSiteCases.TOKEN) == 1, 400);
                // modlb5-1120: the same run, with Run Summary OFF, also reaches the website's F7 board (three players on the tab: not solo).
                c.waitUntil("the F7 board upload reached the relay", mc -> stub.count("POST /site/leaderboards/mod-entry Bearer "
                        + dev.testkit.gametest.logic.ShareSiteCases.TOKEN) == 1, 400);
                JsonObject board = stub.bodies.stream().filter(b -> b.has("cat")).findFirst().orElseThrow();
                c.check("f7".equals(board.get("cat").getAsString()) && board.get("ms").getAsLong() >= 299_000L && board.get("ms").getAsLong() <= 310_000L
                        && board.get("team").getAsInt() == 3 && "F7".equals(board.get("floor").getAsString()), "board upload " + board);
                JsonObject body = stub.bodies.stream().filter(b -> b.has("runs")).findFirst().orElseThrow();
                JsonObject r = body.getAsJsonArray("runs").get(0).getAsJsonObject();
                long ms = r.get("ms").getAsLong();
                c.check(body.getAsJsonArray("runs").size() == 1 && "F7".equals(r.get("floor").getAsString()), "runs " + body);
                c.check(ms >= 299_000L && ms <= 310_000L, "run time " + ms + " ms, expected about 300000: " + body);
                c.check(r.get("done").getAsBoolean(), "the beaten boss was not sent as done: " + body);
                c.check(r.get("secrets").getAsInt() == 8, "own secrets " + r.get("secrets") + ", expected the Stats block's 8");
                JsonArray terms = body.getAsJsonArray("terms");
                c.check(terms != null && terms.size() == 1 && "Panes".equals(terms.get(0).getAsJsonObject().get("type").getAsString())
                        && terms.get(0).getAsJsonObject().get("ms").getAsLong() == 4250L, "terminal solves " + terms);
                c.check(!body.toString().contains(c.onClient(mc -> mc.player.getName().getString())),
                        "the upload names the player (the relay takes the name from the token): " + body);
                int after = c.onClient(mc -> ((Number) Mod.staticCall(PB_STORE, "size")).intValue());
                c.check(after == stored, "Run Summary OFF but the run went into Run History (" + stored + " -> " + after + ")");

                run(c, () -> Mod.staticCall(SHARE, "setEnabled", false));
                c.waitUntil("DELETE /site/stats after OFF", mc -> stub.count("DELETE /site/stats Bearer "
                        + dev.testkit.gametest.logic.ShareSiteCases.TOKEN) == 1, 200);
                shareRun(c, false);
                c.ctx().waitTicks(60);
                c.check(stub.count("POST") == 2, "a run while OFF was uploaded: " + stub.calls);
                c.check(c.onClient(mc -> !(Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun")),
                        "with Run Summary and sharing both OFF a run was still tracked");
                c.note("upload " + body + "; OFF -> " + stub.calls);
            } finally {
                run(c, () -> Mod.staticCall(SHARE, "boardsAnyHostForTest", false));
                run(c, () -> Mod.staticCall(SHARE, "setEnabled", true));
                run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
                run(c, () -> Mod.setField("runsummary.RunSummaryFeature", "finishDelayTicks", -1));
            }
        });
    }

    /** The notice not shown yet (a player who finished the tour before Share To Website): a finished run uploads nothing and
     *  nothing is buffered; after the notice is answered the next run uploads. */
    private static void shareSiteNotice(Session s) {
        s.test("1119-hx-sharesite-notice", c -> {
            try (Settings set = new Settings(c).with("runsummary.RunSummaryConfig", "Enabled", false);
                 dev.testkit.gametest.logic.ShareSiteCases.Stub stub = new dev.testkit.gametest.logic.ShareSiteCases.Stub()) {
                run(c, () -> Mod.staticCall(SHARE, "setEnabled", true));
                run(c, () -> Mod.staticCall(SHARE, "boardsAnyHostForTest", true));
                dungeon(c);
                c.waitUntil("no delete waiting", mc -> !dev.testkit.gametest.logic.ShareSiteCases.pendingDelete(), 100);
                run(c, () -> Mod.staticCall(SHARE, "setNoticeForTest", false));
                stub.calls.clear();
                shareRun(c, false);
                c.ctx().waitTicks(60);
                c.check(stub.count("POST") == 0, "a run before the notice was answered was uploaded: " + stub.calls);
                c.check(c.onClient(mc -> ((Number) Mod.staticCall(SHARE, "termsForTest")).intValue()) == 0, "a terminal solve was kept before the notice");
                run(c, () -> Mod.staticCall(SHARE, "acknowledgeNotice"));
                shareRun(c, true);
                c.waitUntil("POST /site/stats after the notice", mc -> stub.count("POST /site/stats Bearer "
                        + dev.testkit.gametest.logic.ShareSiteCases.TOKEN) == 1, 400);
                c.note("after the notice: " + stub.bodies.get(0));
            } finally {
                run(c, () -> Mod.staticCall(SHARE, "boardsAnyHostForTest", false));
                run(c, () -> Mod.staticCall(SHARE, "setEnabled", true));
                run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
                run(c, () -> Mod.setField("runsummary.RunSummaryFeature", "finishDelayTicks", -1));
            }
        });
    }

    // ---- 107 runsummary personal bests (killer560, 2026-10-15) ---------------------------------------------

    private static final String PB_STORE = "runsummary.RunHistoryStore";
    private static final String PB_CFG = "runsummary.RunSummaryConfig";

    /** One run through the real chat path. {@code defeated}: the boss-kill line; {@code score}: Hypixel's number. */
    private static Object playRun(Session c, boolean defeated, int score, String rank) {
        int before = c.onClient(mc -> ((Number) Mod.staticCall(PB_STORE, "size")).intValue());
        run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
        send(c, "chat.run-start");
        c.waitUntil("a run is tracked", mc -> (Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun"), 40);
        c.ctx().waitTicks(25); // Mort's line (the game clock start) comes 1 s after the arming line
        if (defeated) {
            c.hx().chat("                  ☠ Defeated Necron in 03m 41s");
        }
        send(c, "chat.extra-stats");
        c.hx().chat("             Team Score: " + score + " (" + rank + ")");
        c.waitUntil("the run was stored", mc -> ((Number) Mod.staticCall(PB_STORE, "size")).intValue() > before, 400);
        return c.onClient(mc -> Mod.staticCall(PB_STORE, "latest"));
    }

    /** A wiped run has no Defeated line, so Split Timers is still in its segment when the record is put together. */
    private static void wipeSplit(Session c) throws Exception {
        try (Settings set = new Settings(c).with("runsummary.RunSummaryConfig", "Enabled", true)
                .with("splittimers.SplitTimersConfig", "Enabled", true)) {
            dungeon(c);
            run(c, () -> Mod.staticCall(PB_STORE, "clear"));
            run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
            send(c, "chat.run-start");
            c.waitUntil("a run is tracked", mc -> (Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun"), 40);
            c.ctx().waitTicks(25);
            send(c, "chat.mort-map");
            c.ctx().waitTicks(40);
            send(c, "chat.extra-stats");
            c.hx().chat("             Team Score: 2 (D)");
            c.waitUntil("the run was stored", mc -> ((Number) Mod.staticCall(PB_STORE, "size")).intValue() > 0, 400);
            List<?> splits = c.onClient(mc -> (List<?>) Mod.call(Mod.staticCall(PB_STORE, "latest"), "splits"));
            List<Object> names = c.onClient(mc -> splits.stream().map(s -> Mod.call(s, "name")).toList());
            c.check(names.equals(List.of("Blood Open")), "the wiped run's splits are " + names + ", want [Blood Open]");
        } finally {
            run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
        }
    }

    private static boolean flag(Object record, String name) {
        return (Boolean) Mod.call(record, name);
    }

    /**
     * runfix-1120: Run History's total read 1.1 s over the game's and Split Timers' because the clock started on
     * "Starting in 1 second." instead of Mort's line. The stored run must start at the moment Split Timers' own clock
     * does (Mort's line, 25 ticks after the arming line here) and its total must be end minus that.
     */
    private static void runSummaryStart(Session s) {
        s.test("107-hx-runsummary-start-mort", c -> {
            try (Settings set = new Settings(c).with("runsummary.RunSummaryConfig", "Enabled", true)
                    .with("splittimers.SplitTimersConfig", "Enabled", true)) {
                dungeon(c);
                run(c, () -> Mod.staticCall(PB_STORE, "clear"));
                run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
                long armed = System.currentTimeMillis();
                send(c, "chat.run-start");
                c.waitUntil("a run is tracked", mc -> (Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun"), 40);
                c.ctx().waitTicks(25);
                send(c, "chat.mort-map");
                c.ctx().waitTicks(40);
                c.hx().chat("                  \u2620 Defeated Maxor, Storm, Goldor, and Necron in 03m 24s");
                c.waitUntil("the run was stored", mc -> ((Number) Mod.staticCall(PB_STORE, "size")).intValue() > 0, 400);
                Object rec = c.onClient(mc -> Mod.staticCall(PB_STORE, "latest"));
                long start = ((Number) Mod.call(rec, "startedAtMs")).longValue();
                long end = ((Number) Mod.call(rec, "endedAtMs")).longValue();
                long total = ((Number) Mod.call(rec, "totalMs")).longValue();
                long splitStart = ((Number) c.onClient(mc -> Mod.staticCall("splittimers.SplitTimersFeature", "getRunStartedAtMs"))).longValue();
                c.check(splitStart > 0L, "premise: Split Timers never started its clock (" + splitStart + ")");
                c.check(start == splitStart, "Run History starts at " + (start - armed) + " ms after the arming line, Split Timers at "
                        + (splitStart - armed) + " ms");
                c.check(start - armed >= 1000L, "the stored run started " + (start - armed) + " ms after 'Starting in 1 second.' (Mort came 1250+ ms after it)");
                c.check(total == end - splitStart, "total " + total + " ms is not end - Split Timers start (" + (end - splitStart) + ")");
                c.note("armed -> Mort " + (splitStart - armed) + " ms; stored total " + total + " ms = end - Split Timers start");
            } finally {
                run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
            }
        });
    }

    private static void runSummaryPb(Session s) {
        s.test("1228-hx-runsummary-wipe-split", HxDungeonCases::wipeSplit);
        s.test("107-hx-runsummary-pb", c -> {
            // The jar being compared against may predate the setting: then there is nothing to set, and the run
            // shows what the old build did.
            boolean hasMin = java.util.Arrays.stream(Mod.cls(PB_CFG).getMethods())
                    .anyMatch(m -> m.getName().equals("getPbMinScore"));
            try (Settings set = new Settings(c).with("runsummary.RunSummaryConfig", "Enabled", true)
                    .with(PB_CFG, "AnnouncePersonalBests", true)) {
                if (hasMin) {
                    set.with(PB_CFG, "PbMinScore", 270);
                }
                dungeon(c);
                run(c, () -> Mod.staticCall(PB_STORE, "clear"));
                long mark = LogTap.mark();

                // A wiped run: Hypixel prints the score block ("Team Score: 2 (D)" + EXTRA STATS) but the boss never died.
                // On the broken build this stored a "NEW PB (time)" and said so in chat.
                Object wipe = playRun(c, false, 2, "D");
                c.check(!flag(wipe, "bestTime") && !flag(wipe, "bestScore"),
                        "a wiped run (no Defeated line, score 2) was marked as a personal best");
                c.check(((Number) c.onClient(mc -> Mod.staticCall(PB_STORE, "bestTimeMs", "F7"))).longValue() < 0,
                        "a wiped run became the stored fastest F7 time");

                // A completed run below S with the default S threshold.
                Object low = playRun(c, true, 260, "A");
                c.check(!flag(low, "bestTime") && !flag(low, "bestScore"),
                        "a completed 260 run was marked as a personal best with the S (270) threshold");

                // The same score is fine when it reaches the threshold: completed + 270 -> PB.
                Object s270 = playRun(c, true, 270, "S");
                c.check(flag(s270, "bestTime") && flag(s270, "bestScore"),
                        "a completed 270 run was NOT marked as a personal best (the premise: the feature must act)");

                // S+ threshold: a completed 290 does not count, a completed 300 does.
                try (Settings splus = hasMin ? new Settings(c).with(PB_CFG, "PbMinScore", 300) : new Settings(c)) {
                    Object s290 = playRun(c, true, 290, "S");
                    c.check(!flag(s290, "bestTime") && !flag(s290, "bestScore"),
                            "a completed 290 run counted with the S+ (300) threshold");
                    Object s300 = playRun(c, true, 300, "S+");
                    c.check(flag(s300, "bestScore"), "a completed 300 run was not a score personal best at S+");
                }
                String log = String.join("\n", LogTap.since(mark));
                int announced = log.split("Personal best!", -1).length - 1;
                c.check(announced == 2, "expected exactly 2 'Personal best!' announcements (270 and 300), saw " + announced);

                // Repair: a stored bogus best (never completed) loses its mark, a real one keeps it.
                Object bogus = record(c, null, 2, true, 21109L);
                Object real = record(c, "3m 07s", 304, true, 188374L);
                boolean changed = c.onClient(mc -> (Boolean) Mod.staticCall(PB_STORE, "setRunsForTest",
                        java.util.List.of(bogus, real)));
                c.check(changed, "the repair found nothing to fix");
                java.util.List<?> after = c.onClient(mc -> (java.util.List<?>) Mod.staticCall(PB_STORE, "runs"));
                c.check(!flag(after.get(0), "bestTime"), "the repair left the PB mark on the unfinished run");
                c.check(flag(after.get(1), "bestTime"), "the repair removed the PB mark from a finished 304 run");
                long best = ((Number) c.onClient(mc -> Mod.staticCall(PB_STORE, "bestTimeMs", "F7"))).longValue();
                c.check(best == 188374L, "stored fastest F7 time after repair " + best + ", expected 188374");
                c.note("wipe/260/290 never a PB; 270 and 300 were; 2 announcements; repair cleared the bogus mark");
                run(c, () -> Mod.staticCall(PB_STORE, "clear"));
                run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
            }
        });
    }

    /** A RunRecord through its canonical constructor: everything defaulted except the fields a PB depends on. */
    private static Object record(Session c, String hypixelTime, int hypixelScore, boolean marked, long totalMs) {
        return c.onClient(mc -> {
            try {
                Class<?> k = Mod.cls("runsummary.RunRecord");
                java.lang.reflect.RecordComponent[] comps = k.getRecordComponents();
                Object[] args = new Object[comps.length];
                Class<?>[] types = new Class<?>[comps.length];
                for (int i = 0; i < comps.length; i++) {
                    Class<?> t = comps[i].getType();
                    types[i] = t;
                    String n = comps[i].getName();
                    Object v;
                    if (t == boolean.class) {
                        v = (n.equals("bestTime") || n.equals("bestScore")) && marked;
                    } else if (t == int.class) {
                        v = n.equals("hypixelScore") ? hypixelScore : -1;
                    } else if (t == long.class) {
                        v = n.equals("totalMs") ? totalMs : n.equals("chestProfit") ? Long.MIN_VALUE : 0L;
                    } else if (t == java.util.List.class) {
                        v = java.util.List.of();
                    } else if (t == String.class) {
                        v = n.equals("floor") ? "F7" : n.equals("hypixelTime") ? hypixelTime : null;
                    } else {
                        v = null;
                    }
                    args[i] = v;
                }
                return k.getDeclaredConstructor(types).newInstance(args);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    // ---- 108 rngmeter -----------------------------------------------------------------------------------------

    private static void rngMeter(Session s) {
        s.test("108-hx-rngmeter-location", c -> {
            sidebar(c, "template", "crystal_hollows");
            c.waitUntil("LocationTracker.detectCategory() == 3 (Crystal Nucleus)",
                    mc -> ((Number) Mod.staticCall("rngmeter.LocationTracker", "detectCategory")).intValue() == 3, 40);
            sidebar(c, "template", "dungeon", "floor", "F7");
            c.waitUntil("detectCategory() == 0 (Dungeons)",
                    mc -> ((Number) Mod.staticCall("rngmeter.LocationTracker", "detectCategory")).intValue() == 0, 40);
            sidebar(c, "template", "hub");
            c.waitUntil("detectCategory() == -1 in the hub",
                    mc -> ((Number) Mod.staticCall("rngmeter.LocationTracker", "detectCategory")).intValue() == -1, 40);
            c.note("CH sidebar -> 3, dungeon -> 0, hub -> -1");
        });
        s.test("109-hx-rngmeter-magicfind-forged", c -> {
            send(c, "chat.magic-find-drop");
            c.waitUntil("MagicFindTracker.getLastMagicFind() == 164",
                    mc -> Integer.valueOf(164).equals(Mod.staticCall("rngmeter.MagicFindTracker", "getLastMagicFind")), 40);
            c.ctx().waitTicks(6);
            send(c, "hostile.allchat-magic-find");
            c.ctx().waitTicks(10);
            Object after = c.onClient(mc -> Mod.staticCall("rngmeter.MagicFindTracker", "getLastMagicFind"));
            c.note("real drop -> 164; another player's '(99999% Magic Find)' in all chat -> " + after);
            c.check(Integer.valueOf(164).equals(after), "ANOTHER PLAYER'S all-chat line set the tracked Magic Find to "
                    + after + " (MagicFindTracker :19-20 is an unanchored find() on every chat line, :37-38)");
        });
    }

    // ---- 110 blessings --------------------------------------------------------------------------------------

    private static void blessings(Session s) {
        s.test("110-hx-blessings-footer", c -> {
            Object power = c.onClient(mc -> Mod.enumValue("blessings.Blessing", "POWER"));
            Object wisdom = c.onClient(mc -> Mod.enumValue("blessings.Blessing", "WISDOM"));
            run(c, () -> Mod.staticCall("blessings.BlessingTracker", "reset"));
            // Outside a dungeon the footer is not read (BlessingTracker :32).
            hub(c);
            c.hx().call("tab.set", Hx.args("entries", List.of("§r§b§lArea: §r§7Hub"), "footer", "§r§7Blessing of Wisdom III"));
            c.ctx().waitTicks(10);
            int w0 = c.onClient(mc -> ((Number) Mod.staticCall("blessings.BlessingTracker", "level", wisdom)).intValue());
            c.check(w0 == 0, "a footer outside a dungeon set Wisdom to " + w0);
            // Party chat is never a blessing source (BlessingTracker :17-20).
            dungeon(c);
            c.hx().chat("§9Party §8> §b[MVP§c+§b] HxMateA§f: Blessing of Power X");
            c.ctx().waitTicks(10);
            int p0 = c.onClient(mc -> ((Number) Mod.staticCall("blessings.BlessingTracker", "level", power)).intValue());
            c.check(p0 == 0, "party chat set Power to " + p0);
            dungeon(c, "blessings", List.of("Blessing of Power V", "Blessing of Wisdom III"));
            c.waitUntil("BlessingTracker.level(POWER) == 5 from the footer",
                    mc -> ((Number) Mod.staticCall("blessings.BlessingTracker", "level", power)).intValue() == 5, 40);
            int w = c.onClient(mc -> ((Number) Mod.staticCall("blessings.BlessingTracker", "level", wisdom)).intValue());
            c.check(w == 3, "Wisdom " + w);
            c.note("footer outside dungeon ignored; party chat ignored; dungeon footer -> Power 5, Wisdom 3");
        });
    }

    // ---- 111 dungeonalerts (Class Colors) ----------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void classColors(Session s) {
        s.test("111-hx-dungeonalerts-classcolors", c -> {
            try (Settings set = new Settings(c).field("dungeonalerts.DungeonAlertsConfig", "classColorsEnabled", true)) {
                dungeon(c);
                c.waitUntil("ClassColors.CLASSES has HxMateA",
                        mc -> ((Map<String, ?>) Mod.field("dungeonalerts.ClassColors", "CLASSES")).containsKey("HxMateA"), 60);
                Object cls = c.onClient(mc -> ((Map<String, ?>) Mod.field("dungeonalerts.ClassColors", "CLASSES")).get("HxMateA"));
                c.check(String.valueOf(cls).contains("MAGE"), "HxMateA class " + cls);
                send(c, "hostile.tab-teammate-longname");
                c.ctx().waitTicks(30);
                Map<String, ?> classes = c.onClient(mc -> Map.copyOf((Map<String, ?>) Mod.field("dungeonalerts.ClassColors", "CLASSES")));
                c.check(classes.keySet().stream().noneMatch(k -> k.startsWith("HxAAAA")), "a 22-char tab name was parsed: " + classes);
                c.note("tab -> CLASSES " + classes.keySet() + " (HxMateA=" + cls + "); over-long name refused");
            }
        });
    }

    // ---- 112 dungeonqueue ------------------------------------------------------------------------------------

    private static void dungeonQueue(Session s) {
        s.test("112-hx-dungeonqueue-requeue", c -> {
            try (Settings set = new Settings(c).with("dungeonqueue.DungeonQueueConfig", "Enabled", true)
                    .with("dungeonqueue.DungeonQueueConfig", "DelaySeconds", 1)
                    .with("dungeonqueue.DungeonQueueConfig", "DisableOnLeave", true)) {
                dungeon(c);
                c.hx().stub(null, "instancerequeue");
                resetQueue(c);
                send(c, "hostile.allchat-extra-stats");
                send(c, "hostile.allchat-left");
                assertNoCommand(c, 40, "instancerequeue");
                boolean disabled = c.onClient(mc -> (Boolean) Mod.field("dungeonqueue.DungeonQueueFeature", "disableRequeue"));
                c.check(!disabled, "a forged all-chat leave line disabled the requeue");
                send(c, "chat.extra-stats");
                String cmd = awaitCommand(c, "instancerequeue", 80);
                // Leave line before the end: the next requeue is skipped.
                resetQueue(c);
                long mark = LogTap.mark();
                send(c, "chat.party-left");
                c.waitUntil("disableRequeue after a real leave line",
                        mc -> (Boolean) Mod.field("dungeonqueue.DungeonQueueFeature", "disableRequeue"), 40);
                long before = c.commands().stream().filter(x -> x.startsWith("instancerequeue")).count();
                c.ctx().waitTicks(6);
                send(c, "chat.extra-stats");
                c.ctx().waitTicks(50);
                long after = c.commands().stream().filter(x -> x.startsWith("instancerequeue")).count();
                c.check(after == before, "requeued although a party member left");
                c.check(!logLines(mark, "Skipped - a party member left").isEmpty(), "no 'Skipped' line in chat");
                c.note("forged EXTRA STATS/leave ignored; real EXTRA STATS -> /" + cmd + "; after a real leave -> skipped");
            } finally {
                resetQueue(c);
                hub(c); // PartyTracker keeps a player who left until the dungeon ends: the next case needs a clean party
            }
        });
    }

    /**
     * runfix-1120: Hypixel answers "Only the instance creator can re-queue!" to a member who did not start the run, and
     * Auto Requeue sent /instancerequeue every run anyway. After that answer nothing is sent until the party changes;
     * the creator's own requeue is unchanged, and another player's line with the same words does nothing.
     */
    private static void dungeonQueueNotCreator(Session s) {
        s.test("112-hx-dungeonqueue-notcreator", c -> {
            try (Settings set = new Settings(c).with("dungeonqueue.DungeonQueueConfig", "Enabled", true)
                    .with("dungeonqueue.DungeonQueueConfig", "DelaySeconds", 1)
                    .with("dungeonqueue.DungeonQueueConfig", "DisableOnLeave", true)) {
                dungeon(c);
                c.hx().stub(null, "instancerequeue");
                resetQueue(c);
                send(c, "chat.extra-stats");
                String cmd = awaitCommand(c, "instancerequeue", 80);
                resetQueue(c);
                c.hx().chat("[MVP+] HxMateA: Only the instance creator can re-queue!");
                c.ctx().waitTicks(6);
                c.check(!(Boolean) c.onClient(mc -> Mod.field("dungeonqueue.DungeonQueueFeature", "notCreator")),
                        "another player's chat line with the server's words blocked the requeue");
                c.hx().chat("Only the instance creator can re-queue!");
                c.waitUntil("notCreator after the server's answer",
                        mc -> (Boolean) Mod.field("dungeonqueue.DungeonQueueFeature", "notCreator"), 40);
                long before = c.commands().stream().filter(x -> x.startsWith("instancerequeue")).count();
                send(c, "chat.extra-stats");
                c.ctx().waitTicks(60);
                long after = c.commands().stream().filter(x -> x.startsWith("instancerequeue")).count();
                c.check(after == before, "/instancerequeue was sent after 'Only the instance creator can re-queue!'");
                // The party changes: the next run asks again.
                send(c, "chat.party-left");
                c.waitUntil("notCreator cleared by a party change",
                        mc -> !(Boolean) Mod.field("dungeonqueue.DungeonQueueFeature", "notCreator"), 40);
                resetQueue(c);
                send(c, "chat.extra-stats");
                String again = awaitCommand(c, "instancerequeue", 80);
                c.note("creator -> /" + cmd + "; after the server's answer nothing sent; after a party change -> /" + again);
            } finally {
                resetQueue(c);
                hub(c); // PartyTracker keeps a player who left until the dungeon ends: the next case needs a clean party
            }
        });
    }

    private static void resetQueue(Session c) {
        run(c, () -> {
            Mod.setField("dungeonqueue.DungeonQueueFeature", "notCreator", false);
            Mod.setField("dungeonqueue.DungeonQueueFeature", "requeuedThisRun", false);
            Mod.setField("dungeonqueue.DungeonQueueFeature", "disableRequeue", false);
            Mod.setField("dungeonqueue.DungeonQueueFeature", "pendingTicks", -1);
        });
    }

    // ---- 113 autokick -----------------------------------------------------------------------------------------

    /**
     * Auto Kick is Party Finder only since mod 95d9e514 (2026-10-11; killer560, 2026-10-09: "Auto kick is only something
     * to be used during the party finder stage while you are queuing for a run."): the old in-run Kick Specific mode and
     * its ActionMode enum are gone. A "Party Finder > Name joined the dungeon group!" server line, out of a dungeon,
     * looks the joiner up and kicks one slower than the floor's limit. Forged: the same text inside another player's
     * all-chat line (AutoKickFeature.PF_JOINED is anchored at "^Party Finder > ") must not even be judged.
     */
    private static void autoKick(Session s) {
        s.test("113-hx-autokick", c -> {
            String cfgName = "autokick.AutoKickConfig";
            Object cfg = c.onClient(mc -> Mod.cfg(cfgName));
            Object f7 = c.onClient(mc -> Mod.enumValue(cfgName + "$Floor", "F7"));
            Object fixed = c.onClient(mc -> Mod.enumValue(cfgName + "$FloorSource", "FIXED"));
            Object sPlus = c.onClient(mc -> Mod.enumValue(cfgName + "$TimeMode", "S_PLUS"));
            Object oldSource = c.onClient(mc -> Mod.call(cfg, "getFloorSource"));
            Object oldQueue = c.onClient(mc -> Mod.call(cfg, "getQueueFloor"));
            Object oldMode = c.onClient(mc -> Mod.call(cfg, "getTimeMode"));
            int oldTarget = c.onClient(mc -> ((Number) Mod.call(cfg, "getTargetSeconds", f7)).intValue());
            try (Settings set = new Settings(c).with(cfgName, "Enabled", true)
                    .custom(() -> {
                        Mod.call(cfg, "setFloorSource", fixed);
                        Mod.call(cfg, "setQueueFloor", f7);
                        Mod.call(cfg, "setTimeMode", sPlus);
                        Mod.call(cfg, "setTargetSeconds", f7, 240);
                    }, () -> {
                        Mod.call(cfg, "setFloorSource", oldSource);
                        Mod.call(cfg, "setQueueFloor", oldQueue);
                        Mod.call(cfg, "setTimeMode", oldMode);
                        Mod.call(cfg, "setTargetSeconds", f7, oldTarget);
                        pfCache().remove("hxslow");
                    })) {
                hub(c);
                run(c, () -> {
                    Mod.setField("autokick.AutoKickFeature", "lastKickAtMs", 0L);
                    pfStats("HxSlow", "5:00");
                });
                int d0 = kickDecisions(c).size();
                // Forged: another player types the Party Finder line in all chat.
                c.hx().chat("§7[VIP] HxEvil§f: Party Finder > HxSlow joined the dungeon group! (Mage Level 40)");
                assertNoCommand(c, 50, "p kick");
                List<String> after = kickDecisions(c);
                c.check(after.size() == d0, "a forged line was judged: " + after.subList(d0, after.size()));
                // Real: the server's line, a joiner whose F7 S+ (5:00) is slower than the 4:00 limit.
                c.hx().chat("§dParty Finder §f> §bHxSlow §ejoined the dungeon group! (§bMage Level 40§e)");
                String cmd = awaitCommand(c, "p kick", 100);
                c.check(cmd.equals("p kick HxSlow"), "kicked the wrong name: /" + cmd);
                List<String> all = kickDecisions(c);
                c.note("forged PF line in all chat -> nothing judged, no kick in 2.5 s; real PF join, F7 S+ 5:00 over 4:00 -> /"
                        + cmd + " " + all.subList(d0, all.size()));
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> pfCache() {
        return (Map<String, Object>) Mod.field("partyfinder.PartyFinderStatsApi", "CACHE");
    }

    /** A Party Finder lookup answer for {@code name} with an F7 S+ time, as AutoKick2Cases seeds it. */
    private static void pfStats(String name, String sPlusF7) {
        JsonObject normal = new JsonObject();
        JsonObject sp = new JsonObject();
        sp.addProperty("floor_7", sPlusF7);
        normal.add("s_plus", sp);
        normal.add("s", new JsonObject());
        try {
            Object st = Mod.cls("partyfinder.PartyFinderStatsApi$PlayerStats").getDeclaredConstructor(double.class,
                    int.class, double.class, JsonObject.class, JsonObject.class, JsonObject.class, long.class)
                    .newInstance(40.0, 1000, 8.0, normal, new JsonObject(), null, System.currentTimeMillis());
            pfCache().put(name.toLowerCase(java.util.Locale.ROOT), st);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> kickDecisions(Session c) {
        return c.onClient(mc -> (List<String>) Mod.staticCall("autokick.AutoKickFeature", "decisions"));
    }

    // ---- 114 doorkeys -----------------------------------------------------------------------------------------

    private static void doorKeys(Session s) {
        s.test("114-hx-doorkeys-stand", c -> {
            try (Settings set = new Settings(c).with("doorkeys.DoorKeysConfig", "Enabled", true)
                    .with("doorkeys.DoorKeysConfig", "HighlightWither", true)) {
                dungeon(c);
                double[] at = c.scenario().playerPosition();
                c.hx().removeStands();
                // Forged: a key-shaped name that is not the fixed "Wither Key" (DoorKeysFeature :74, equals()).
                c.hx().stand(at[0] + 2, at[1], at[2], "§7[VIP] HxEvil§f: Wither Key");
                c.hx().stand(at[0] - 2, at[1], at[2], "§8Wither Keys");
                c.ctx().waitTicks(30);
                Object none = c.onClient(mc -> Mod.field("doorkeys.DoorKeysFeature", "currentKey"));
                c.check(none == null, "a look-alike stand was taken for the Wither Key: " + none);
                // The name memo (util/EntityNames): a stand already read as a look-alike is found once renamed.
                c.ctx().runOnClient(mc -> {
                    for (var e : mc.level.entitiesForRendering()) {
                        if (e.getCustomName() != null && e.getCustomName().getString().endsWith("Wither Keys")) {
                            e.setCustomName(net.minecraft.network.chat.Component.literal("§8Wither Key"));
                        }
                    }
                });
                c.waitUntil("the renamed stand is taken for the Wither Key",
                        mc -> Mod.field("doorkeys.DoorKeysFeature", "currentKey") != null, 60);
                c.hx().removeStands();
                c.waitUntil("currentKey let go with the stands",
                        mc -> Mod.field("doorkeys.DoorKeysFeature", "currentKey") == null, 60);
                c.hx().stand(at[0], at[1], at[2] + 3, "§8Wither Key");
                c.waitUntil("DoorKeysFeature.currentKey is the 'Wither Key' stand",
                        mc -> Mod.field("doorkeys.DoorKeysFeature", "currentKey") != null, 60);
                c.note("look-alike names ignored; '§8Wither Key' stand -> currentKey set");
            } finally {
                c.hx().removeStands();
            }
        });
    }

    // ---- 115 architect ------------------------------------------------------------------------------------------

    private static void architect(Session s) {
        s.test("115-hx-architect-draft", c -> {
            String self = self(c);
            boolean cheat = Mod.isCheat();
            try (Settings set = new Settings(c).with("architect.ArchitectDraftConfig", "ClickMessage", true)
                    .with("architect.ArchitectDraftConfig", (cheat ? "AutoGet" : "ClickMessage"), true)) {
                dungeon(c);
                run(c, () -> Mod.setField("architect.ArchitectDraftFeature", "lastMs", 0L));
                long mark = LogTap.mark();
                // Forged: Oruo's line quoted in all chat (ArchitectDraftFeature :44 is anchored at ^[STATUE]).
                c.hx().chat("§7[VIP] HxEvil§f: [STATUE] Oruo the Omniscient: " + self + " chose the wrong answer!");
                assertNoCommand(c, 20, "gfs");
                c.check(logLines(mark, "Architect's First Draft").isEmpty(), "a forged fail line produced a draft prompt");
                // Real: shape from :44 with this client's own name.
                c.hx().chat("§4[STATUE] Oruo the Omniscient§r§f: §r§b" + self + " §r§cchose the wrong answer! I shall never forget this moment of misrememberance.");
                if (cheat) {
                    String cmd = awaitCommand(c, "gfs", 60);
                    c.check(cmd.equals("gfs architect_first_draft 1"), "/" + cmd);
                    c.note("forged ignored; own Quiz fail -> /" + cmd + " (Auto Get, cheat jar)");
                } else {
                    c.waitUntil("the clickable draft line in chat",
                            mc -> !logLines(mark, "Click to get an Architect's First Draft").isEmpty(), 60);
                    c.note("forged ignored; own Quiz fail -> click message (legit jar)");
                }
            }
        });
    }

    /**
     * Hypixel's answer to one /gfs lets the next item be asked for at once; until it answers nothing goes out. All of it runs
     * inside the 5 s a request may stay unanswered, so the timeout cannot be what let the later ones through.
     */
    private static void gfsSecond(Session c) {
        String GFS = "gfs.LegitGfs";
        String SACKS = "util.SackCommands";
        boolean was = c.onClient(mc -> (Boolean) Mod.staticCall(GFS, "isEnabled"));
        try {
            hub(c);
            c.hx().stub(null, "gfs");
            c.hx().give(4, "minecraft:air");
            run(c, () -> {
                Mod.staticCall(GFS, "setEnabled", true);
                Mod.staticCall(SACKS, "answered");
            });
            c.ctx().waitTicks(5);
            type(c, "/k gfs pearl");
            long at = System.currentTimeMillis();
            awaitCommand(c, "gfs ender_pearl 16", 40);
            c.hx().chat("Moved over to the Dungeon Hub.");
            c.ctx().waitTicks(3);
            type(c, "/k gfs boom");
            c.waitUntil("the refusal line", mc -> ((java.util.List<net.minecraft.client.multiplayer.chat.GuiMessage>) Mod.field(dev.testkit.compat.McCompat.chat(mc), "allMessages"))
                    .stream().anyMatch(g -> g.content().getString().contains("Can't refill Superboom TNT here")), 60);
            c.check(commandsStarting(c, "gfs").size() == 1, "before Hypixel answered the server saw " + commandsStarting(c, "gfs"));
            c.hx().chat("Moved 16 Ender Pearl from your Sacks to your inventory.");
            c.ctx().waitTicks(3);
            type(c, "/k gfs boom");
            awaitCommand(c, "gfs superboom_tnt 64", 20);
            c.hx().chat("You have no Superboom TNT in your Sacks!");
            c.ctx().waitTicks(3);
            type(c, "/k gfs leap");
            awaitCommand(c, "gfs spirit_leap 16", 20);
            long took = System.currentTimeMillis() - at;
            c.check(took < 4800, "premise: the three requests took " + took + " ms, want them inside the 5 s timeout");
            c.note(commandsStarting(c, "gfs") + " in " + took + " ms");
        } finally {
            run(c, () -> {
                Mod.staticCall(GFS, "setEnabled", was);
                Mod.staticCall(SACKS, "answered");
            });
        }
    }

    // ---- 115 Auto GFS on a server with no /gfs --------------------------------------------------------------------

    /**
     * killer560 (2026-10-15): p3sim chat full of "Unknown or incomplete command ... gfs ender_pearl 16<--[HERE]". This
     * server has no /gfs either (HxResponders registers the root only when a case asks, 140 is later), so Auto GFS must
     * send once, read vanilla's unknown-command reply, stop, and say so once. Main resent every check interval.
     */
    private static void autoGfsUnknown(Session s) {
        s.test("115-hx-autogfs-unknown-command", c -> {
            if (!Mod.isCheat()) {
                c.skipLegit("legit jar: Auto GFS is cheat-only, nothing to send");
                return;
            }
            String cfg = "cheatutils.CheatUtilsConfig";
            try (Settings set = new Settings(c).with(cfg, "AutoGfsEnabled", true).with(cfg, "GfsPearls", true)
                    .with(cfg, "GfsLeaps", false).with(cfg, "GfsSuperbooms", false).with(cfg, "GfsJerries", false)
                    .with(cfg, "GfsSkipIfNone", false).with(cfg, "GfsDungeonKuudraOnly", false)
                    .with(cfg, "GfsIntervalSec", 5)) {
                // Reset before dungeon(c) opens the gate: the feature's own first check then is the one counted, never an earlier
                // send whose unknown answer a later reset would undo.
                resetSackCommands(c); // 115-hx-architect-draft's /gfs got the same answer a moment ago
                run(c, () -> {
                    Mod.setField("cheatutils.AutoGfsFeature", "lastCheckMs", 0L);
                    Mod.setField("cheatutils.AutoGfsFeature", "lastCommandMs", 0L);
                });
                long mark = LogTap.mark();
                dungeon(c);
                String cmd = awaitCommand(c, "gfs", 200);
                c.check(cmd.equals("gfs ender_pearl 16"), "first command /" + cmd);
                c.ctx().waitTicks(400); // 20 s = four 5 s check intervals; main sent one per interval
                List<String> sent = commandsStarting(c, "gfs");
                c.check(!logLines(mark, "Unknown or incomplete command").isEmpty(),
                        "the server never answered unknown command, so the case did not exercise the stop");
                c.check(sent.size() == 1, "/gfs sent " + sent.size() + " times in 20 s: " + sent);
                int stops = logLines(mark, "no more automatic /gfs").size();
                c.check(stops == 1, "the stop was logged " + stops + " times (want exactly once)");
                c.note("/" + cmd + " once -> unknown command -> stopped, logged once; 20 s later still " + sent.size() + " send");
            } finally {
                resetSackCommands(c);
            }
        });
    }

    private static void resetSackCommands(Session c) {
        run(c, () -> {
            try {
                Mod.setField("util.SackCommands", "dead", false);
            } catch (AssertionError | RuntimeException e) {
                System.out.println("[115-hx-autogfs-unknown-command] no util.SackCommands on this jar: " + e.getMessage());
            }
        });
    }

    // ---- 116 puzzle NPC lines (Quiz) ------------------------------------------------------------------------------

    private static void quiz(Session s) {
        s.test("116-hx-puzzle-quiz-lines", c -> {
            try (Settings set = new Settings(c).with("puzzlesolvers.QuizSolverConfig", "Enabled", true)) {
                dungeon(c);
                run(c, () -> Mod.setField("puzzlesolvers.QuizSolverFeature", "triviaAnswers", null));
                send(c, "hostile.allchat-quiz-year");
                c.ctx().waitTicks(10);
                c.check(c.onClient(mc -> Mod.field("puzzlesolvers.QuizSolverFeature", "triviaAnswers")) == null,
                        "a forged all-chat question set the Quiz answers");
                send(c, "chat.quiz-year");
                c.waitUntil("QuizSolverFeature.triviaAnswers set by Oruo's question",
                        mc -> Mod.field("puzzlesolvers.QuizSolverFeature", "triviaAnswers") != null, 40);
                // QuizSolverFeature :152: the SkyBlock year, computed exactly as the mod does.
                long year = ((System.currentTimeMillis() / 1000L) - 1560276000L) / 446400L + 1;
                send(c, "hostile.allchat-quiz-answer");
                c.ctx().waitTicks(6);
                c.hx().chat("§6 ⓑ §aYear " + year);
                c.waitUntil("option ⓑ marked correct", mc -> {
                    Object[] options = (Object[]) Mod.field("puzzlesolvers.QuizSolverFeature", "options");
                    return (Boolean) Mod.field(options[1], "correct");
                }, 40);
                boolean a = c.onClient(mc -> (Boolean) Mod.field(((Object[]) Mod.field("puzzlesolvers.QuizSolverFeature", "options"))[0], "correct"));
                c.check(!a, "the forged all-chat 'ⓐ' answer marked option ⓐ");
                c.note("forged question/answer ignored; real question -> answers [Year " + year + "]; 'ⓑ Year " + year + "' -> option b");
            }
        });
    }

    // ---- 117 livemap (hx map item) -----------------------------------------------------------------------------

    private static void liveMap(Session s) {
        s.test("117-hx-livemap-map-item", c -> {
            try (Settings set = new Settings(c).with("livemap.LiveMapConfig", "Enabled", true)) {
                dungeon(c);
                run(c, () -> Mod.staticCall("livemap.DungeonMapScanner", "reset"));
                // Forged: no 16/18-pixel entrance run (color 30, DungeonMapScanner :37, :258-283) - noise only.
                c.hx().call("surface.map", "id", 9002, "rects", List.of(List.of(5, 5, 10, 3, 30), List.of(40, 40, 16, 16, 63)));
                c.hx().give(8, "minecraft:filled_map[map_id=9002]");
                c.ctx().waitTicks(40);
                c.check(!c.onClient(mc -> (Boolean) Mod.staticCall("livemap.DungeonMapScanner", "isCalibrated")),
                        "a map with no entrance room calibrated");
                // Real shape: entrance 16x16 at (5,5) -> room size 16, start corner (5,5) for F7 (:270-276);
                // a normal room (63) two cells right, center 34 = cleared (:203); a door (63) between them.
                c.hx().call("surface.map", "id", 9001, "rects", List.of(
                        List.of(5, 5, 16, 16, 30),
                        List.of(25, 5, 16, 16, 63), List.of(31, 11, 4, 4, 34),
                        List.of(21, 11, 4, 4, 63)));
                c.hx().give(8, "minecraft:filled_map[map_id=9001]");
                c.waitUntil("DungeonMapScanner.isCalibrated()",
                        mc -> (Boolean) Mod.staticCall("livemap.DungeonMapScanner", "isCalibrated"), 80);
                c.waitUntil("cell 2 classified as a cleared room", mc ->
                        ((Number) Mod.staticCall("livemap.DungeonMapScanner", "kindAt", 2)).intValue() == 1
                                && ((Number) Mod.staticCall("livemap.DungeonMapScanner", "stateAt", 2)).intValue() == 1, 40);
                int k0 = c.onClient(mc -> ((Number) Mod.staticCall("livemap.DungeonMapScanner", "kindAt", 0)).intValue());
                int k1 = c.onClient(mc -> ((Number) Mod.staticCall("livemap.DungeonMapScanner", "kindAt", 1)).intValue());
                c.check(k0 == 1, "entrance cell kind " + k0);
                c.check(k1 == 3, "door cell kind " + k1 + " (3 = door)");
                c.note("noise map not calibrated; entrance+room+door map -> calibrated, cell0 room, cell1 door, cell2 cleared room");
            } finally {
                c.hx().call("give", "slot", 8, "stack", "minecraft:air");
            }
        });
    }

    /** Share Extra Data's map item from a map item really held, and none from one that was a sim floor's. */
    private static void mapShare(Session s) {
        s.test("1227-hx-mapshare-item", c -> {
            try (Settings set = new Settings(c).with("livemap.LiveMapConfig", "Enabled", true)) {
                dungeon(c);
                run(c, () -> Mod.staticCall("livemap.DungeonMapScanner", "reset"));
                c.hx().call("surface.map", "id", 9011, "rects", List.of(
                        List.of(5, 5, 16, 16, 30), List.of(25, 5, 16, 16, 63), List.of(21, 11, 4, 4, 63)));
                c.hx().give(8, "minecraft:filled_map[map_id=9011]");
                c.waitUntil("DungeonMapScanner.isCalibrated()",
                        mc -> (Boolean) Mod.staticCall("livemap.DungeonMapScanner", "isCalibrated"), 80);
                c.ctx().waitTicks(10);
                List<?> items = c.onClient(mc -> (List<?>) Mod.staticCall("livemap.MapShareCollector", "collectForTest"));
                c.check(items.size() == 1, "one item from the held map, got " + items.size());
                String item = (String) items.get(0);
                c.check(item.contains("\"pixelsGz\"") && item.length() < 8000, "the picture goes packed; item of " + item.length() + " characters");
                run(c, () -> Mod.staticCall("livemap.DungeonMapScanner", "markSimForTest"));
                int sim = c.onClient(mc -> ((List<?>) Mod.staticCall("livemap.MapShareCollector", "collectForTest")).size());
                c.check(sim == 0, "a sim floor's map was copied");
                c.note("real map -> 1 packed item of " + item.length() + " characters; sim map -> none");
            } finally {
                run(c, () -> Mod.staticCall("livemap.DungeonMapScanner", "reset"));
                c.hx().call("give", "slot", 8, "stack", "minecraft:air");
            }
        });
    }

    // ---- 118 interop ------------------------------------------------------------------------------------------

    private static void interop(Session s) {
        s.test("118-hx-interop-party-flags", c -> {
            try (Settings set = new Settings(c).with("interop.InteropConfig", "Enabled", true)
                    .with("interop.InteropConfig", "ChatParsing", true)) {
                dungeon(c);
                Object mimic = c.onClient(mc -> Mod.enumValue("interop.PartyInteropState$Flag", "MIMIC_KILLED"));
                run(c, () -> Mod.staticCall("interop.PartyInteropState", "reset"));
                send(c, "hostile.allchat-mimic");
                c.hx().chat("§9Party §8> §b[MVP§c+§b] HxMateA§f: the mimic is in the room below");
                c.ctx().waitTicks(10);
                c.check(!c.onClient(mc -> (Boolean) Mod.staticCall("interop.PartyInteropState", "flag", mimic)),
                        "forged/loose mimic text set MIMIC_KILLED");
                send(c, "chat.party-mimic");
                c.waitUntil("PartyInteropState.flag(MIMIC_KILLED)",
                        mc -> (Boolean) Mod.staticCall("interop.PartyInteropState", "flag", mimic), 40);
                c.check(c.onClient(mc -> (Boolean) Mod.staticCall("interop.InteropFeature", "mimicKilled")),
                        "InteropFeature.mimicKilled() false");
                c.note("all-chat quote and 'the mimic is in the room below' ignored; 'Mimic Killed!' from a party mate -> flag");
                run(c, () -> Mod.staticCall("interop.PartyInteropState", "reset"));
            }
        });
    }

    // ---- 119 teammates ----------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void teammates(Session s) {
        s.test("119-hx-teammates-esp", c -> {
            dev.testkit.gametest.TestEnemy bot = null;
            try (Settings set = new Settings(c).with("teammates.TeammatesConfig", "Enabled", true)
                    .with("teammates.TeammatesConfig", "HighlightSelf", true)
                    .with("teammates.TeammatesConfig", "ThroughWalls", true)) {
                double[] at = c.scenario().playerPosition();
                bot = dev.testkit.gametest.TestEnemy.named("Tm", "A").at(at[0] + 2, at[1], at[2]).frozen(true)
                        .spawn(c.ctx(), c.server());
                String botName = c.onClient(mc -> {
                    for (net.minecraft.world.entity.player.Player p : mc.level.players()) {
                        if (p != mc.player) {
                            return p.getGameProfile().name();
                        }
                    }
                    return null;
                });
                c.check(botName != null, "premise: the bot player is not visible to the client");
                // The bot is on the dungeon tab as a teammate - but its UUID is an offline v3, not a v4 player.
                sidebar(c, "template", "dungeon", "floor", "F7");
                tab(c, "template", "dungeon", "players", List.of(player(self(c), "Archer", null), player(botName, "Mage", null)));
                c.waitUntil("Teammates targets include the client itself", mc -> {
                    Map<Integer, Integer> t = (Map<Integer, Integer>) Mod.field("teammates.TeammatesFeature", "targets");
                    return t.containsKey(mc.player.getId());
                }, 60);
                int botId = c.onClient(mc -> {
                    for (net.minecraft.world.entity.player.Player p : mc.level.players()) {
                        if (p != mc.player) {
                            return p.getId();
                        }
                    }
                    return -1;
                });
                int version = c.onClient(mc -> {
                    for (net.minecraft.world.entity.player.Player p : mc.level.players()) {
                        if (p != mc.player) {
                            return p.getUUID().version();
                        }
                    }
                    return -1;
                });
                Map<Integer, Integer> targets = c.onClient(mc -> Map.copyOf((Map<Integer, Integer>) Mod.field("teammates.TeammatesFeature", "targets")));
                c.check(!targets.containsKey(botId), "a non-v4 (NPC-shaped) player listed on the tab was highlighted");
                c.note("self highlighted; tab-listed bot " + botName + " (UUID v" + version + ") not highlighted: " + targets.keySet());
            } finally {
                if (bot != null) {
                    bot.remove();
                }
            }
        });
    }
}
