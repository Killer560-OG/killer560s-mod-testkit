package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;

/**
 * Auto Debuff through a whole M7 Phase 5 of the boss sim, on the real arena: five dragons, each dead 50 ticks after it appeared
 * (about what one lives on Hypixel), the next one counting down a second later. For every dragon the case prints and judges when
 * he was at its spot, the shots before it, the wand's delay behind its appearance, the hits, and how far its hitbox was. The sim
 * has no Ice Spray, no whip and no GrimAC: the wand's use is the mod's own count, and the wire is judged by the boss suite's cases.
 */
final class SimBossDebuff1222 {

    static final String MAGE = "1222-boss-autodebuff-five";
    static final String HEALER = "1222-boss-autodebuff-five-healer";
    static final String HUMAN = "1223-boss-autodebuff-five-human";

    private static final String AD = "com.killer560.hub.autodebuff.";
    private static final String FEATURE = AD + "AutoDebuffFeature";
    private static final String DRAGON = "com.killer560.hub.witherdragons.WitherDragon";
    private static final String FIGHT = "com.killer560.hub.bosssim.BossFight";
    /**
     * Red and Purple 2 s apart, with the arena's longest way between them: Purple is the other team's, he cannot be there. Then
     * Orange and, 2 s behind it, Blue, 36 blocks on: he has to leave Orange after its spray and a hit, and the wand is still on its
     * cooldown when Blue comes: a Mage's is ready 10 ticks later, a Healer's not while Blue lives. Then Green alone.
     */
    private static final int[] ORDER = {0, 4, 1, 3, 2};
    private static final int LIFE = 50;

    private static final class Row {
        private int there = -99, shots, age = -1, hits, alive;
        private double gaps, far;
        private boolean gone;
    }

    private SimBossDebuff1222() {
    }

    static void run(String name, ClientGameTestContext ctx, List<String> f) throws Exception {
        boolean healer = name.equals(HEALER);
        boolean human = name.equals(HUMAN);
        Object cfg = ModUnderTest.config(AD + "AutoDebuffConfig");
        Object[] dragons = Class.forName(DRAGON).getEnumConstants();
        Method spot = Class.forName(FEATURE).getDeclaredMethod("spot", Class.forName(DRAGON));
        Field current = Class.forName(FEATURE).getDeclaredField("current");
        spot.setAccessible(true);
        current.setAccessible(true);
        Row[] rows = {new Row(), new Row(), new Row(), new Row(), new Row()};
        int[] count = new int[4];
        int[] bad = new int[2]; // ticks in lava, ticks dead
        order(ORDER);
        SimClasses1116.pick(ctx, healer ? "HEALER" : "MAGE", 50);
        try {
            SimBossTests.start(ctx, "P5", true);
            SimBossTests.command(ctx, "attribute @p minecraft:movement_speed base set 0.40");
            SimBossTests.command(ctx, "clear @p");
            SimBossTests.command(ctx, "item replace entity @p hotbar.1 with bow[custom_data={id:\"LAST_BREATH\"}]");
            SimBossTests.command(ctx, "item replace entity @p hotbar.2 with blaze_rod[custom_data={id:\"ICE_SPRAY_WAND\"}]");
            SimBossTests.command(ctx, "item replace entity @p hotbar.3 with iron_sword[custom_data={id:\"" + (healer ? "FLAMING_FLAY" : "HYPERION") + "\"}]");
            SimBossTests.command(ctx, "item replace entity @p inventory.0 with arrow 64");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                counts(count);
                for (String on : new String[]{"setOnMage", "setOnHealer", "setMeleeAfter", "setWalk", "setEnabled"}) {
                    ModUnderTest.set(cfg, on, true);
                }
                if (human) ModUnderTest.set(cfg, "setHuman", true);
            });
            for (int i = 0; i < 2000 && !(rows[0].gone && rows[1].gone && rows[2].gone && rows[3].gone && rows[4].gone); i++) {
                ctx.waitTicks(1);
                boolean kill = ctx.computeOnClient(mc -> {
                    try {
                        return tick(mc, dragons, rows, spot, current.get(null), count, bad);
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                });
                if (kill) {
                    SimBossTests.serverRun(ctx, s -> ModUnderTest.staticCall(FIGHT, "testHit", new Class<?>[]{String.class}, new Object[]{"dragon"}));
                }
            }
            for (int k = 0; k < ORDER.length; k++) {
                Row r = rows[ORDER[k]];
                String who = String.valueOf(SimBossTests.field(dragons[ORDER[k]], "colourName"));
                SimBossTests.println(name, String.format(Locale.ROOT, "%d %s: at its spot with %d ticks left, %d shot(s), wand %d tick(s) after it"
                                + " appeared, %d hit(s) in the %d ticks it lived, its hitbox %.1f blocks off on average and %.1f at most",
                        k + 1, who, r.there, r.shots, r.age, r.hits, r.alive, r.alive == 0 ? -1 : r.gaps / r.alive, r.far));
                boolean apart = k == 1, close = k == 3;
                want(f, r.alive > 0, who + " never appeared");
                int late = human ? close ? 30 : 8 : close ? 14 : 1;
                want(f, apart || close && healer || r.age >= 0 && r.age <= late, who + ": wand " + r.age + " tick(s) after it appeared, want 0 to " + late);
                want(f, apart || close || r.there >= 12, who + ": at its spot with " + r.there + " ticks left, want 12 or more");
                want(f, apart || close || r.shots >= 1, who + ": no Last Breath shot before it");
                want(f, apart || r.hits >= (k == 2 ? 1 : 3), who + ": only " + r.hits + " hit(s)");
            }
            want(f, bad[0] == 0, bad[0] + " tick(s) in lava");
            want(f, bad[1] == 0, bad[1] + " tick(s) dead");
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setEnabled", false);
                if (human) ModUnderTest.set(cfg, "setHuman", false);
            });
            order(null);
            SimBossTests.cleanup(ctx);
            SimClasses1116.pick(ctx, "MAGE", 50);
        }
    }

    private static void want(List<String> f, boolean ok, String message) {
        if (!ok) f.add(message);
    }

    private static void order(int[] order) {
        ModUnderTest.staticCall(FIGHT, "dragonOrderForTest", new Class<?>[]{int[].class}, new Object[]{order});
    }

    /** Shots, sprays, swings, uses: the feature's own totals. */
    private static void counts(int[] into) {
        String[] names = {"shots", "sprays", "swings", "uses"};
        for (int i = 0; i < names.length; i++) into[i] = (Integer) SimBossTests.call(FEATURE, names[i]);
    }

    /** One client tick; true when a dragon has lived long enough. */
    private static boolean tick(Minecraft mc, Object[] dragons, Row[] rows, Method spot, Object on, int[] count, int[] bad)
            throws ReflectiveOperationException {
        int[] now = new int[4];
        counts(now);
        bad[0] += mc.player.isInLava() ? 1 : 0;
        bad[1] += mc.player.isAlive() ? 0 : 1;
        boolean kill = false;
        for (int d = 0; d < dragons.length; d++) {
            Row r = rows[d];
            EnderDragon e = SimBossTests.dragonIn(mc, dragons[d]);
            if (dragons[d] == on) {
                BlockPos at = (BlockPos) spot.invoke(null, on);
                if (r.there == -99 && Math.hypot(mc.player.getX() - at.getX() - 0.5, mc.player.getZ() - at.getZ() - 0.5) < 1.7) {
                    r.there = "SPAWNING".equals(String.valueOf(SimBossTests.spec(on, "state"))) ? (Integer) SimBossTests.spec(on, "timeToSpawn") : -r.alive;
                }
                r.shots += now[0] - count[0];
                r.hits += now[2] - count[2] + now[3] - count[3];
                if (now[1] > count[1] && r.age < 0) r.age = (Integer) SimBossTests.call(FEATURE, "lastSprayAge");
            }
            if (e == null) {
                r.gone |= r.alive > 0;
                continue;
            }
            r.alive++;
            double gap = Math.sqrt(e.getBoundingBox().distanceToSqr(mc.player.getEyePosition()));
            r.gaps += gap;
            r.far = Math.max(r.far, gap);
            kill |= r.alive == LIFE;
        }
        System.arraycopy(now, 0, count, 0, 4);
        return kill;
    }
}
