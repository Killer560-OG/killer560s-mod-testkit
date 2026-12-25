package dev.testkit.gametest.logic;

import dev.testkit.compat.McEntities;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 1222-logic-picked-calls: features that used to call a class of a module their own does not require, each on the classes of
 * a jar picked without it ({@link PickedLoader}): the call that threw NoClassDefFoundError there now does the feature's work.
 * <pre>
 * Dungeon Map      without the automation library: its hooks install, with no insta-clear recorder, and a new run drops
 *                  the party data
 * Interactive Map  brings the warp engine; Stream Safe brings its window library
 * core alone       a teammate's Melody progress
 * Enchant Colors   without Slot Text: the levels of a chat line's Roman numerals
 * Profit Tracker   without Croesus Profit: the tracker list, minus Croesus
 * Chat In Menus    without Chat Tabs and Copy Chat: whether a click is on the chat
 * Object Hider     without Auto Puzzles: hides an arrow stuck in a block, not a flying one
 * AP3              without Auto Sprint: puts a dropped sprint back
 * </pre>
 * Each is its own check, so one that breaks does not hide the next.
 */
final class PickedCalls1222Cases {

    static final String NAME = "1222-logic-picked-calls";

    private PickedCalls1222Cases() {
    }

    static void run(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (PickedLoader.cannot() != null) {
            Scenario.skipped(NAME, PickedLoader.cannot());
            return;
        }
        LogicCase.runOffClient(ctx, NAME, c -> calls(ctx, c));
    }

    private interface Step {
        /** Null when it is right, else what is wrong. */
        String wrong(PickedLoader pick) throws Throwable;
    }

    /** Runs the step on the client thread, on the classes of a jar with {@code id} and without any of {@code absent}. */
    private static void on(ClientGameTestContext ctx, LogicCase c, String id, List<String> absent, String what, Step step) {
        String wrong;
        try {
            PickedLoader pick = PickedLoader.of(id);
            List<String> there = absent.stream().filter(pick::holds).toList();
            wrong = there.isEmpty() ? ctx.computeOnClient(mc -> {
                try {
                    return step.wrong(pick);
                } catch (Throwable t) {
                    return "threw " + t + " <- " + LogicCase.rootCause(t);
                }
            }) : "the pick holds " + there + ", so it shows nothing";
        } catch (Exception | AssertionError e) {
            wrong = "no such pick: " + LogicCase.rootCause(e);
        }
        c.check(id + ": " + what, wrong == null, wrong);
    }

    private static String holds(PickedLoader pick, String... classes) {
        List<String> gone = List.of(classes).stream().filter(k -> !pick.holds(k + ".class")).toList();
        return gone.isEmpty() ? null : "the pick lacks " + gone;
    }

    private static void calls(ClientGameTestContext ctx, LogicCase c) {
        on(ctx, c, "livemap", List.of("livemap/autoclear/ClearExecutor", "autosecret/"), "the map's hooks install", p -> {
            p.call("livemap.MapHooks", "install");
            String names = String.valueOf(p.field("livemap.LiveMapFeature", "CONSUMERS").get(null));
            return names.contains("LiveMap") && !names.contains("InstaClear") ? null : "scan consumers " + names;
        });
        if (Mod.isCheat()) {
            on(ctx, c, "interactivemap", List.of(), "comes with the map and the warp engine",
                    p -> holds(p, "gui/tab/InteractiveMapTab", "livemap/LiveMapHudElement", "livemap/autoclear/ClearExecutor"));
            on(ctx, c, "streamsafe", List.of(), "comes with its switches and its window library",
                    p -> holds(p, "gui/tab/StreamSafeTab", "streamer/StreamerMode", "util/Win32"));
        }
        on(ctx, c, "core", List.of("autoclear/", "fastleap/"), "a teammate's Melody row reads as the full jar's percent", p -> {
            Object full = Mod.staticCall("bridge.BridgeTables", "melodyPercentForClayRow", 3);
            Object got = p.call("bridge.BridgeTables", "melodyPercentForClayRow", 3);
            return full.equals(got) && (Integer) full > 0 ? null : "expected " + full + ", got " + got;
        });
        on(ctx, c, "livemap", List.of("autoclear/"), "a new run drops the party's data", p -> {
            @SuppressWarnings("unchecked")
            Map<String, String> sent = (Map<String, String>) p.field("partydata.PartyDataFeature", "SENT").get(null);
            sent.put("counter", "1");
            p.call("partydata.PartyDataFeature", "resetRun");
            return sent.isEmpty() ? null : "still holds " + sent;
        });
        on(ctx, c, "enchantcolors", List.of("slottext/"), "reads the levels of a chat line", p -> {
            Component line = Component.literal("\u00a79Sharpness VII, \u00a79Critical VI, \u00a79Looting 4");
            Map<String, Integer> full = new HashMap<>();
            Map<String, Integer> got = new HashMap<>();
            Mod.staticCall("enchantcolors.EnchantColorsFeature", "textLevels", List.of(line), full, new HashMap<String, Boolean>());
            p.call("enchantcolors.EnchantColorsFeature", "textLevels", List.of(line), got, new HashMap<String, Boolean>());
            return full.equals(got) && full.containsValue(7) && full.containsValue(6) ? null : "expected " + full + ", got " + got;
        });
        on(ctx, c, "profittracker", List.of("croesus/CroesusTrackerScreen"), "lists the trackers it has", p -> {
            p.call("gui.profit.ProfitSources", "install");
            String names = String.valueOf(p.call("gui.profit.ProfitTracker", "available"));
            return !names.contains("CROESUS") && names.contains("BAZAAR_FLIP") == Mod.isCheat() ? null : "trackers " + names;
        });
        on(ctx, c, "chatingui", List.of("chattabs/", "copychat/"), "knows a click beside the chat", p ->
                Boolean.FALSE.equals(p.call("chatingui.ChatInGuiFeature", "overChat", new ChatScreen("", false), 1.0e6, -100.0)) ? null
                        : "a click far beside the chat counts as on it");
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            ctx.waitTicks(5);
            on(ctx, c, "objecthider", List.of("autopuzzles/AutoPuzzlesFeature"), "hides a grounded arrow", p -> {
                Object cfg = p.call("objecthider.ObjectHiderConfig", "getInstance");
                p.field("objecthider.ObjectHiderConfig", "objectHiderEnabled").set(cfg, true);
                p.field("objecthider.ObjectHiderConfig", "hideGroundedArrows").set(cfg, true);
                p.field("util.SkyblockGate", "onSkyblock").set(null, true);
                AbstractArrow arrow = (AbstractArrow) McEntities.ARROW.create(Minecraft.getInstance().level, EntitySpawnReason.COMMAND);
                Object flying = p.call("objecthider.ObjectHiderFeature", "shouldHideEntity", arrow);
                Mod.call(arrow, "setInGround", true);
                Object stuck = p.call("objecthider.ObjectHiderFeature", "shouldHideEntity", arrow);
                return Boolean.FALSE.equals(flying) && Boolean.TRUE.equals(stuck) ? null : "flying hidden " + flying + ", stuck hidden " + stuck;
            });
            if (Mod.isCheat()) {
                on(ctx, c, "ap3", List.of("autosprint/"), "puts a dropped sprint back", p -> {
                    var player = Minecraft.getInstance().player;
                    player.setSprinting(false);
                    p.call("ap3.Ap3Executor", "repairSprint", player, true);
                    boolean back = player.isSprinting();
                    player.setSprinting(false);
                    return back ? null : "the player does not sprint";
                });
            }
        }
    }
}
