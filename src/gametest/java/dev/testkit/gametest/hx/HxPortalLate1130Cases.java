package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch portaltint-1130 (killer560 11-30: on F7 the Watcher's portal stayed plain purple at score 268). Hypixel places
 * the Watcher's portal about 4 s AFTER his "You have proven yourself" line, and F7's boss arena holds decorative nether
 * portal blocks within 12 chunks of the blood room: the scan at the line took those and never looked again.
 * 1130-preboss-portal-late builds, before the line, a portal in F7's boss area (x, z > -7) and one in another room of the
 * grid (Mushroom has its own), fires the line, then builds the Watcher's portal in front of the player 3 s later, and requires
 * every one of its blocks to be tinted and no boss-area block among the tinted ones.
 */
final class HxPortalLate1130Cases {

    private static final int AT_X = -24, AT_Y = 130, AT_Z = -24;

    private HxPortalLate1130Cases() {
    }

    static void register(Session s) {
        s.test("1130-preboss-portal-late", HxPortalLate1130Cases::body);
    }

    /** An obsidian frame 4 wide, 5 high along x at (x, y, z) with its 2 x 3 portal; returns the portal blocks. */
    private static List<BlockPos> portal(Session c, int x, int y, int z) {
        c.server().command("fill " + x + " " + y + " " + z + " " + (x + 3) + " " + (y + 4) + " " + z + " minecraft:obsidian");
        c.server().command("fill " + (x + 1) + " " + (y + 1) + " " + z + " " + (x + 2) + " " + (y + 3) + " " + z + " minecraft:nether_portal[axis=x]");
        List<BlockPos> out = new ArrayList<>();
        for (int dx = 1; dx <= 2; dx++) {
            for (int dy = 1; dy <= 3; dy++) {
                out.add(new BlockPos(x + dx, y + dy, z));
            }
        }
        return out;
    }

    private static void clear(Session c, int x, int y, int z) {
        c.server().command("fill " + x + " " + y + " " + z + " " + (x + 3) + " " + (y + 4) + " " + z + " minecraft:air");
    }

    private static void body(Session c) throws Exception {
        Vec3 home = c.onClient(mc -> mc.player.position());
        int bossX = 40, bossY = 170, bossZ = 40, roomX = -60;
        String area = (AT_X - 48) + " " + (AT_Z - 16) + " " + (bossX + 16) + " " + (bossZ + 16);
        c.server().command("forceload add " + area);
        c.server().command("fill " + (AT_X - 8) + " " + (AT_Y - 1) + " " + (AT_Z - 8) + " " + (AT_X + 8) + " " + (AT_Y - 1) + " " + (AT_Z + 8) + " minecraft:stone");
        c.server().command("fill " + (AT_X - 8) + " " + AT_Y + " " + (AT_Z - 8) + " " + (AT_X + 8) + " " + (AT_Y + 8) + " " + (AT_Z + 8) + " minecraft:air");
        c.server().command("tp @a " + (AT_X + 0.5) + " " + AT_Y + " " + (AT_Z + 0.5) + " 0 0");
        try {
            c.waitUntil("standing at the spot", mc -> mc.player.blockPosition().equals(new BlockPos(AT_X, AT_Y, AT_Z)), 100);
            portal(c, bossX, bossY, bossZ);
            portal(c, roomX, AT_Y, AT_Z);
            c.ctx().waitTicks(20);
            try (Settings set = new Settings(c).with(HxDocDhud1101Cases.SCORE_CFG, "Enabled", false)
                    .with(HxDocDhud1101Cases.SCORE_CFG, "CryptReminder", false)
                    .with(HxDocDhud1101Cases.SCORE_CFG, "PreBossWarning", true)
                    .with(HxDocDhud1101Cases.SCORE_CFG, "PreBossMageOnly", false)
                    .with(HxDocDhud1101Cases.SCORE_CFG, "PreBossPermanent", false)
                    .with(HxDocDhud1101Cases.SCORE_CFG, "PreBossPortalColor", true)
                    .with(HxDocDhud1101Cases.SCORE_CFG, "ScoreWarningSound", false)) {
                dungeon(c, "crypts", 2, "secrets", 10, "secretsPercent", "30.0", "rooms", 20);
                sidebar(c, "template", "dungeon", "floor", "F7", "time", "05m 00s", "cleared", 80);
                run(c, () -> {
                    Mod.staticCall(HxDocDhud1101Cases.WARN, "reset");
                    Mod.setField("livemap.LiveMapFeature", "bossLatched", false);
                    Mod.setField("secrets.DungeonState", "bossPhaseActive", false);
                    Mod.setField("scorecalc.ScoreCalculatorFeature", "inBoss", false);
                    Mod.setField("scorecalc.ScoreCalculatorFeature", "bloodDone", false);
                    Mod.setField("scorecalc.ScoreCalculatorFeature", "expectingBloodUpdate", false);
                });
                c.hx().chat(HxDocDhud1101Cases.WATCHER_LINE);
                // Hypixel's portal comes ~4 s after the line (logger, 11-30 16:06:37 line, 16:06:41.96 blocks).
                c.ctx().waitTicks(60);
                List<BlockPos> real = portal(c, AT_X - 1, AT_Y, AT_Z + 4);
                c.waitUntil("Watcher's portal tinted", mc -> {
                    if (((Number) Mod.staticCall(HxDocDhud1101Cases.WARN, "portalColor")).intValue() == 0) {
                        return false;
                    }
                    List<?> got = (List<?>) Mod.field(HxDocDhud1101Cases.WARN, "portalBlocks");
                    return got.containsAll(real);
                }, 160);
                List<?> got = c.onClient(mc -> new ArrayList<>((List<?>) Mod.field(HxDocDhud1101Cases.WARN, "portalBlocks")));
                int frames0 = c.onClient(mc -> ((Number) Mod.staticCall(HxDocDhud1101Cases.WARN, "portalFrames")).intValue());
                c.ctx().waitTicks(10);
                int frames1 = c.onClient(mc -> ((Number) Mod.staticCall(HxDocDhud1101Cases.WARN, "portalFrames")).intValue());
                long boss = got.stream().filter(o -> o instanceof BlockPos p && p.getX() > -7 && p.getZ() > -7).count();
                System.out.println("PORTALLATE blocks=" + got.size() + " boss=" + boss + " frames=" + (frames1 - frames0));
                if (boss != 0) {
                    throw new AssertionError(boss + " boss-area portal blocks tinted: " + got);
                }
                if (frames1 <= frames0) {
                    throw new AssertionError("tint found but not drawn (portalFrames " + frames0 + " -> " + frames1 + ")");
                }
            }
        } finally {
            clear(c, bossX, bossY, bossZ);
            clear(c, roomX, AT_Y, AT_Z);
            clear(c, AT_X - 1, AT_Y, AT_Z + 4);
            c.server().command("tp @a " + home.x + " " + home.y + " " + home.z);
            c.server().command("forceload remove " + area);
            run(c, () -> Mod.setField("livemap.LiveMapFeature", "bossLatched", false));
        }
    }
}
