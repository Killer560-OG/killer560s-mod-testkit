package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.ArmorStand;

import java.util.List;
import java.util.UUID;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch alpha-paul-score-1224 (his 12-23 alpha runs counted Paul's +10 from MAIN's mayor while alpha's was Diana: the
 * game's sidebar score sat 10 under ours). 2710-hx-alpha-paul: with main's mayor reading Paul (election result and the
 * Custom Scoreboard cache), a main server counts +10 and alpha does not; then alpha shows its own mayor outside the dungeon
 * (tab line, then hub name tag) and the bonus follows that one. The Custom Scoreboard Mayor line follows it too.
 */
final class HxAlphaPaul1224Cases {

    private static final String SCF = "scorecalc.ScoreCalculatorFeature";
    private static final String CFG = "scorecalc.ScoreCalculatorConfig";
    private static final String MAIN_PAUL = "{\"success\":true,\"mayor\":{\"name\":\"Paul\",\"perks\":[{\"name\":\"EZPZ\","
            + "\"description\":\"+10 score\"}]}}";

    private HxAlphaPaul1224Cases() {
    }

    static void register(Session s) {
        s.test("2710-hx-alpha-paul", HxAlphaPaul1224Cases::body);
    }

    private static int bonus(Session c) {
        Object r = c.onClient(mc -> Mod.staticCall(SCF, "currentResult"));
        return r == null ? -1 : ((Number) Mod.call(r, "bonus")).intValue();
    }

    /** The mod goes by the last sidebar that named a server; the dungeon sidebar here names none, so the address decides. */
    private static void forgetSidebarServer(Session c) {
        run(c, () -> Mod.setField("secrets.DungeonState", "serverSeen", new java.lang.ref.WeakReference<Object>(null)));
    }

    private static void expectBonus(Session c, String what, int want) {
        forgetSidebarServer(c);
        c.ctx().waitTicks(25);
        c.check(bonus(c) == want, what + ": bonus " + bonus(c) + ", want " + want);
    }

    private static void hub(Session c) {
        c.hx().sidebar("§e§lSKYBLOCK", "§712/24/26 §8m3J", "", " §7⏣ §bDungeon Hub", "", "§ealpha.hypixel.net");
        c.waitUntil("out of the dungeon", mc -> !(Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon"), 200);
    }

    private static String boardMayor(Session c) {
        return c.onClient(mc -> String.valueOf(Mod.call(Mod.enumValue("scoreboard.ScoreboardEntry", "MAYOR"), "lines",
                Mod.cfg("scoreboard.CustomScoreboardConfig"))));
    }

    private static void body(Session c) throws Exception {
        String ipWas = c.onClient(mc -> mc.getCurrentServer().ip);
        UUID tabId = UUID.fromString("00000000-0000-4000-8000-000000001224");
        ArmorStand[] npc = new ArmorStand[1];
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)
                .field(CFG, "paulMode", Mod.enumValue(CFG + "$PaulMode", "AUTO"))
                .custom(() -> Minecraft.getInstance().getCurrentServer().ip = "mc.hypixel.net",
                        () -> Minecraft.getInstance().getCurrentServer().ip = ipWas)) {
            run(c, () -> {
                Mod.setField(SCF, "fetchedPaul", Boolean.TRUE);
                Mod.setField(SCF, "electionFetchedAtMs", System.currentTimeMillis());
                Mod.staticCall("scoreboard.ScoreboardExtraData", "parseElection", MAIN_PAUL);
            });
            dungeon(c, "crypts", 2, "rooms", 10);
            forgetSidebarServer(c);
            // An earlier case's boss latch, bat or prince would carry over in the same world.
            run(c, HxBatCases::newRunNow);
            c.waitUntil("an estimate with crypts 2 and main's Paul", mc -> {
                Object r = Mod.staticCall(SCF, "currentResult");
                return r != null && ((Number) Mod.call(r, "bonus")).intValue() == 12;
            }, 200);
            String mainLine = boardMayor(c);
            c.check(mainLine.contains("Paul"), "main server board Mayor line: " + mainLine);

            run(c, () -> Minecraft.getInstance().getCurrentServer().ip = "alpha.hypixel.net");
            expectBonus(c, "alpha, no alpha mayor seen (main has Paul)", 2);
            String unknown = boardMayor(c);
            c.check(unknown.equals("[]"), "alpha board Mayor line with no alpha mayor seen: " + unknown);

            hub(c);
            run(c, () -> {
                Minecraft mc = Minecraft.getInstance();
                tabPlayer(mc, tabId, "!A-a");
                // tabPlayer sends no display name, and Hypixel's tab lines are display names.
                mc.getConnection().getPlayerInfo(tabId).setTabListDisplayName(Component.literal("Mayor: Paul"));
            });
            c.waitUntil("alpha mayor read from the tab line", mc -> "Paul".equals(Mod.staticCall("util.AlphaServer", "mayor")), 120);
            run(c, () -> tabGone(Minecraft.getInstance(), List.of(tabId)));
            dungeon(c, "crypts", 2, "rooms", 10);
            expectBonus(c, "alpha mayor Paul", 12);

            hub(c);
            run(c, () -> {
                Minecraft mc = Minecraft.getInstance();
                ArmorStand stand = new ArmorStand(EntityTypes.ARMOR_STAND, mc.level);
                stand.setId(912240);
                stand.setPos(mc.player.getX() + 2, mc.player.getY(), mc.player.getZ());
                stand.setInvisible(true);
                stand.setNoGravity(true);
                stand.setCustomName(Component.literal("§6Mayor Diana"));
                mc.level.addEntity(stand);
                npc[0] = stand;
            });
            c.waitUntil("alpha mayor read from the hub name tag", mc -> "Diana".equals(Mod.staticCall("util.AlphaServer", "mayor")), 120);
            String diana = boardMayor(c);
            c.check(diana.contains("Diana") && !diana.contains("Paul"), "alpha board Mayor line: " + diana);
            dungeon(c, "crypts", 2, "rooms", 10);
            expectBonus(c, "alpha mayor Diana (main has Paul)", 2);

            run(c, () -> Minecraft.getInstance().getCurrentServer().ip = "mc.hypixel.net");
            expectBonus(c, "back on main", 12);
        } finally {
            run(c, () -> {
                tabGone(Minecraft.getInstance(), List.of(tabId));
                if (npc[0] != null) npc[0].remove(Entity.RemovalReason.DISCARDED);
                Mod.setField(SCF, "fetchedPaul", null);
            });
        }
    }
}
