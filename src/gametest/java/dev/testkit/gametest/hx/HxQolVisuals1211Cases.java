package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import static dev.testkit.gametest.hx.HxKit.*;

/** QoL Visuals (qolvisuals-1211): settings persist, the two ranges cull beyond and keep within, each hider acts. */
final class HxQolVisuals1211Cases {

    private static final String CFG = "qolvisuals.QolVisualsConfig";
    private static final String V = "qolvisuals.QolVisuals";
    private static final int NONE = Integer.MAX_VALUE;

    private HxQolVisuals1211Cases() {
    }

    static void register(Session s) {
        s.test("1211-hx-qolvisuals-persist", HxQolVisuals1211Cases::persist);
        s.test("1211-hx-qolvisuals-ranges", HxQolVisuals1211Cases::ranges);
        s.test("1211-hx-qolvisuals-particles", HxQolVisuals1211Cases::particles);
        s.test("1211-hx-qolvisuals-view", HxQolVisuals1211Cases::view);
    }

    private static long count(Session c, String field) {
        return (Long) c.onClient(mc -> Mod.staticField(V, field));
    }

    private static void run(Session c, String cmd) {
        c.server().command("execute as " + self(c) + " at " + self(c) + " run " + cmd);
    }

    /** Every setting is saved to disk and read back by a fresh load; the off state is the default. */
    private static void persist(Session c) throws Exception {
        String[] bools = {"Enabled", "HideExplosions", "HidePotionSwirls", "HideFireworks", "HideGlyphs", "HideSplashes",
                "NoDamageTilt", "NoUnderwaterTint", "SeeOutOfBlocks"};
        try (Settings set = new Settings(c)) {
            for (String b : bools) {
                set.with(CFG, b, true);
            }
            set.with(CFG, "NameTagRange", 20).with(CFG, "ArmorStandRange", 30);
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.cfg(CFG), "save");
                Mod.staticCall(CFG, "load");
            });
            for (String b : bools) {
                boolean on = (Boolean) c.onClient(mc -> Mod.get(CFG, "is" + b));
                c.check(on, b + " did not survive save and load");
            }
            c.check((Integer) c.onClient(mc -> Mod.get(CFG, "getNameTagRange")) == 20, "Name Tag Range did not persist");
            c.check((Integer) c.onClient(mc -> Mod.get(CFG, "getArmorStandRange")) == 30, "Armor Stand Range did not persist");
            c.ctx().runOnClient(mc -> {
                Mod.set(CFG, "setNameTagRange", 1);
                Mod.set(CFG, "setArmorStandRange", NONE);
            });
            c.check((Integer) c.onClient(mc -> Mod.get(CFG, "getNameTagRange")) == 4, "a range under 4 must clamp to 4");
            c.check((Integer) c.onClient(mc -> Mod.get(CFG, "getArmorStandRange")) == NONE, "no limit must stay no limit");
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "save"));
        }
    }

    /** A named husk and an armor stand 10 blocks ahead: culled with a 4 block range, untouched with 64 and with the switch off. */
    private static void ranges(Session c) throws Exception {
        String tag = "{NoAI:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"qolt\"],CustomName:'\"Qol Husk\"',CustomNameVisible:1b}";
        String stand = "{NoGravity:1b,Tags:[\"qolt\"],CustomName:'\"Qol Stand\"',CustomNameVisible:1b}";
        run(c, "kill @e[tag=qolt]");
        try (Settings set = new Settings(c).with(CFG, "NameTagRange", NONE).with(CFG, "ArmorStandRange", NONE)) {
            run(c, "positioned ^ ^ ^10 run summon husk ~ ~ ~ " + tag);
            run(c, "positioned ^ ^ ^10 run summon armor_stand ~ ~ ~ " + stand);
            c.ctx().waitTicks(20);
            set.with(CFG, "Enabled", true).with(CFG, "NameTagRange", 64).with(CFG, "ArmorStandRange", 64);
            long n0 = count(c, "namesCulled"), s0 = count(c, "standsCulled");
            c.ctx().waitTicks(30);
            c.check(count(c, "namesCulled") == n0, "a name tag 10 blocks away was culled by a 64 block range");
            c.check(count(c, "standsCulled") == s0, "an armor stand 10 blocks away was culled by a 64 block range");
            set.with(CFG, "NameTagRange", 4).with(CFG, "ArmorStandRange", 4);
            c.ctx().waitTicks(30);
            long n1 = count(c, "namesCulled"), s1 = count(c, "standsCulled");
            c.note("culled with range 4: names " + (n1 - n0) + ", stands " + (s1 - s0));
            c.check(n1 > n0, "no name tag was culled by a 4 block range");
            c.check(s1 > s0, "no armor stand was culled by a 4 block range");
            set.with(CFG, "Enabled", false);
            long n2 = count(c, "namesCulled"), s2 = count(c, "standsCulled");
            c.ctx().waitTicks(30);
            c.check(count(c, "namesCulled") == n2 && count(c, "standsCulled") == s2, "culling continued with the switch off");
        } finally {
            run(c, "kill @e[tag=qolt]");
        }
    }

    private static long burst(Session c, String particle) {
        long before = count(c, "particlesHidden");
        run(c, "particle " + particle + " ~ ~1 ~3 0.2 0.2 0.2 0 5 force");
        c.ctx().waitTicks(10);
        return count(c, "particlesHidden") - before;
    }

    /** Each particle hider hides its own particles and none of the others'; with the switch off nothing is hidden. */
    private static void particles(Session c) throws Exception {
        String[][] rows = {{"HideExplosions", "explosion"}, {"HidePotionSwirls", "witch"}, {"HideFireworks", "firework"},
                {"HideGlyphs", "portal"}, {"HideSplashes", "splash"}};
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)) {
            for (String[] r : rows) {
                c.check(burst(c, r[1]) == 0, r[1] + " was hidden with " + r[0] + " off");
                try (Settings one = new Settings(c).with(CFG, r[0], true)) {
                    long hidden = burst(c, r[1]);
                    c.note(r[0] + " hid " + hidden + " " + r[1] + " particles");
                    c.check(hidden > 0, r[0] + " hid no " + r[1] + " particles");
                    c.check(burst(c, "flame") == 0, r[0] + " hid flame particles");
                    set.with(CFG, "Enabled", false);
                    c.check(burst(c, r[1]) == 0, r[1] + " was hidden with the card off");
                    set.with(CFG, "Enabled", true);
                }
            }
        }
    }

    /** Damage tilt, underwater tint and the in-block overlay each cancel their draw only while their switch is on. */
    private static void view(Session c) throws Exception {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)) {
            long t0 = count(c, "tiltsCanceled");
            c.ctx().waitTicks(10);
            c.check(count(c, "tiltsCanceled") == t0, "damage tilt was canceled with its switch off");
            set.with(CFG, "NoDamageTilt", true);
            c.ctx().waitTicks(10);
            c.check(count(c, "tiltsCanceled") > t0, "damage tilt was not canceled with its switch on");

            run(c, "fill ~-1 ~ ~-1 ~1 ~3 ~1 water");
            c.ctx().waitTicks(15);
            long w0 = count(c, "watersCanceled");
            c.ctx().waitTicks(10);
            c.check(count(c, "watersCanceled") == w0, "the underwater tint was canceled with its switch off");
            set.with(CFG, "NoUnderwaterTint", true);
            c.ctx().waitTicks(10);
            c.check(count(c, "watersCanceled") > w0, "the underwater tint was not canceled with its switch on");
            run(c, "fill ~-1 ~ ~-1 ~1 ~3 ~1 air");
            c.ctx().waitTicks(10);

            run(c, "setblock ~ ~1 ~ stone");
            c.ctx().waitTicks(10);
            long b0 = count(c, "wallsCanceled");
            c.ctx().waitTicks(10);
            c.check(count(c, "wallsCanceled") == b0, "the in-block overlay was canceled with its switch off");
            set.with(CFG, "SeeOutOfBlocks", true);
            c.ctx().waitTicks(10);
            c.check(count(c, "wallsCanceled") > b0, "the in-block overlay was not canceled with its switch on");
        } finally {
            run(c, "fill ~-1 ~ ~-1 ~1 ~3 ~1 air");
        }
    }
}
