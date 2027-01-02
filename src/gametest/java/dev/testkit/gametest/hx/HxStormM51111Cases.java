package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.function.Predicate;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Storm Bow and Auto M5 (mod stormm5-1111), cheat jar only. Every case proves on the wire that the feature acted, and
 * GrimAC (default and experimental checkouts) judges the session.
 * <ul>
 *   <li>1111-stormbow-release: holding right click with a Last Breath releases it at charge tick 35 (setting 34.25),
 *       then swaps to the Terminator (a later server tick than the release) and walks forward for Walk Ticks.</li>
 *   <li>1111-same-stormbow-dig / -swap / -usekey / -tp: his left click, hotbar scroll (between two Last Breaths), use
 *       click or teleport accept in the release ticks; the release still goes out and so does his action.</li>
 *   <li>1111-autom5-fight: Livid's welcome line, then the walk to mid by keys, the Ragnarock cast (swap, use, swap back
 *       after invulnerability) and hits on the real Livid with the aim on its head.</li>
 *   <li>1214-autolivid-spray (autolivid-icespray-1214): the Ice Spray switch swaps to the wand, uses it once, swaps back and
 *       hits on; -off and -nowand; -range: a Mage 5 blocks out sprays, 12 blocks out does not; -same-*-use / -swap.</li>
 *   <li>1111-same-autom5-use / -swap / -tp / -attack: the same fight with his use, scroll, teleport accept or attack in
 *       the feature's ticks.</li>
 *   <li>1216-autolivid-stop-slotback (audit-boss-1216): Debuff Only with the wand out, Escape stops the run and the
 *       sword he held goes back in hand; -same-*-use: his use lands in the tick of that swap.</li>
 *   <li>1215-autolivid-builtin-mid: the mid spot is the built-in 5, 70, 42 (the fights above walk to it with nothing
 *       saved); a file from the Set Mid Here days loads, and its mid keys are gone on the next save.</li>
 * </ul>
 */
final class HxStormM51111Cases {

    private static final String F7 = "f7spots.WitherAimSpotsConfig";
    private static final String STORM = "f7spots.StormBowFeature";
    private static final String M5 = "boss.AutoM5Feature";
    private static final String LB = "minecraft:bow[custom_data={id:\"LAST_BREATH\"},item_name=\"Last Breath\"]";
    private static final String TERM = "minecraft:bow[custom_data={id:\"TERMINATOR\"},item_name=\"Terminator\"]";
    private static final String RAG = "minecraft:iron_axe[custom_data={id:\"RAGNAROCK_AXE\"},item_name=\"Ragnarock Axe\"]";
    private static final String ICE = "minecraft:blaze_rod[custom_data={id:\"ICE_SPRAY_WAND\"},item_name=\"Ice Spray Wand\"]";
    private static final String SWORD = "minecraft:diamond_sword";

    private HxStormM51111Cases() {
    }

    static void register(Session s) {
        s.test("1111-stormbow-release", c -> stormRelease(c, false));
        s.test("1223-stormbow-keep-slot", c -> stormRelease(c, true));
        s.test("1111-same-stormbow-dig", c -> stormSame(c, SameTick.Act.DIG));
        s.test("1111-same-stormbow-swap", c -> stormSame(c, SameTick.Act.SWAP));
        s.test("1111-same-stormbow-usekey", c -> stormSame(c, SameTick.Act.USE_KEY));
        s.test("1111-same-stormbow-tp", c -> stormSame(c, SameTick.Act.TP));
        // Flags are judged in m5: only experimental Grim's InvalidInteractTarget on the client-only Livids is allowed.
        s.testExpectingFlags("1214-autolivid-spray", c -> spray(c, null, 1));
        s.testExpectingFlags("1214-autolivid-spray-off", c -> spray(c, null, 0));
        s.testExpectingFlags("1214-autolivid-spray-nowand", c -> spray(c, null, 2));
        s.testExpectingFlags("1214-same-autolivid-spray-use", c -> spray(c, SameTick.Act.USE, 1));
        s.testExpectingFlags("1214-same-autolivid-spray-swap", c -> spray(c, SameTick.Act.SWAP, 1));
        s.testExpectingFlags("1214-autolivid-spray-range", c -> {
            beam(c, null, false, 50.5);
            beam(c, null, false, 57.5);
        });
        s.testExpectingFlags("1214-autolivid-debuff-range", c -> beam(c, null, false, 50.5, true));
        // item-timers-1223: a Mage's wand is ready again after a quarter of the 5 s, and is cast again then.
        s.testExpectingFlags("1223-autolivid-mage-spray", c -> beam(c, null, false, 50.5, false, "Mage"));
        s.testExpectingFlags("1223-same-autolivid-mage-spray-use", c -> beam(c, SameTick.Act.USE, false, 50.5, false, "Mage"));
        s.testExpectingFlags("1111-autom5-fight", c -> m5(c, null));
        s.testExpectingFlags("1111-same-autom5-use", c -> m5(c, SameTick.Act.USE));
        s.testExpectingFlags("1111-same-autom5-swap", c -> m5(c, SameTick.Act.SWAP));
        s.testExpectingFlags("1111-same-autom5-tp", c -> m5(c, SameTick.Act.TP));
        s.testExpectingFlags("1111-same-autom5-attack", c -> m5(c, SameTick.Act.ATTACK));
        // autolivid-1208: F5, a movement key at the welcome line, and Debuff Only (Ice Spray alone).
        s.testExpectingFlags("1208-autolivid-f5-fight", c -> m5(c, null, "F5", false, false));
        s.testExpectingFlags("1208-autolivid-key-keeps-fight", c -> m5(c, null, "M5", false, true));
        s.testExpectingFlags("1208-autolivid-debuff-only", c -> m5(c, null, "M5", true, false));
        s.testExpectingFlags("1209-autolivid-livid-respawn", c -> m5(c, null, "M5", false, false, true));
        s.testExpectingFlags("1209-autolivid-far-mid", c -> m5(c, null, "M5", false, false, false, 1));
        s.testExpectingFlags("1209-autolivid-no-way-chat", c -> m5(c, null, "M5", false, false, false, 2));
        s.testExpectingFlags("1209-same-autolivid-far-use", c -> m5(c, SameTick.Act.USE, "M5", false, false, false, 1));
        s.testExpectingFlags("1209-same-autolivid-far-tp", c -> m5(c, SameTick.Act.TP, "M5", false, false, false, 1));
        s.testExpectingFlags("1213-autolivid-late-floor", c -> m5(c, null, "M5", false, false, false, 3));
        s.testExpectingFlags("1213-autolivid-mage-beam", c -> beam(c, null, false));
        s.testExpectingFlags("1213-autolivid-mage-only", c -> beam(c, null, true));
        s.testExpectingFlags("1213-same-autolivid-beam-use", c -> beam(c, SameTick.Act.USE, false));
        s.testExpectingFlags("1213-same-autolivid-beam-tp", c -> beam(c, SameTick.Act.TP, false));
        s.testExpectingFlags("1208-autolivid-debuff-f5", c -> m5(c, null, "F5", true, false));
        s.testExpectingFlags("1208-same-autolivid-debuff-use", c -> m5(c, SameTick.Act.USE, "M5", true, false));
        s.testExpectingFlags("1208-same-autolivid-debuff-swap", c -> m5(c, SameTick.Act.SWAP, "M5", true, false));
        s.test("1215-autolivid-builtin-mid", HxStormM51111Cases::builtinMid);
        s.testExpectingFlags("1216-autolivid-stop-slotback", c -> stopSlotBack(c, null));
        s.testExpectingFlags("1216-same-autolivid-stop-use", c -> stopSlotBack(c, SameTick.Act.USE));
        s.testExpectingFlags("1223-autolivid-keep-slot", HxStormM51111Cases::keepSlot);
    }

    private static void builtinMid(Session c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Livid is cheat-only");
            return;
        }
        String cfg = HxAlerts1025Cases.LIVID_CFG;
        Object mid = c.onClient(mc -> Mod.field(M5, "MID"));
        c.check(new BlockPos(5, 70, 42).equals(mid), "built-in mid is " + mid + ", want 5, 70, 42");
        for (java.lang.reflect.Method m : Mod.cls(cfg).getDeclaredMethods()) {
            c.check(!m.getName().contains("MidSpot"), "the config still has " + m.getName());
        }
        java.nio.file.Path file = c.onClient(mc -> (java.nio.file.Path) Mod.staticCall("util.ModPaths", "config",
                "killer560smod-lividsolver.json"));
        c.onClient(mc -> Mod.call(Mod.cfg(cfg), "save"));
        String before = java.nio.file.Files.readString(file);
        try {
            com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(before).getAsJsonObject();
            o.addProperty("m5MidSet", true);
            o.addProperty("m5MidX", 9);
            o.addProperty("m5MidY", 106);
            o.addProperty("m5MidZ", 46);
            o.addProperty("m5Mid", false);
            java.nio.file.Files.writeString(file, o.toString());
            c.onClient(mc -> Mod.staticCall(cfg, "load"));
            c.check(Boolean.FALSE.equals(c.onClient(mc -> Mod.call(Mod.cfg(cfg), "isM5Mid"))), "the old file did not load (Walk To Mid)");
            c.onClient(mc -> Mod.call(Mod.cfg(cfg), "save"));
            String after = java.nio.file.Files.readString(file);
            c.check(!after.contains("m5MidSet") && !after.contains("m5MidX") && !after.contains("m5MidY")
                    && !after.contains("m5MidZ"), "the saved file still carries a mid spot: " + after);
            c.check(after.contains("\"m5Mid\""), "the Walk To Mid switch was not saved");
        } finally {
            java.nio.file.Files.writeString(file, before);
            c.onClient(mc -> Mod.staticCall(cfg, "load"));
        }
    }

    private static void asClass(Session c, String cls) {
        dev.testkit.gametest.hx.HxKit.tab(c, "template", "dungeon", "players", java.util.List.of(
                dev.testkit.gametest.hx.HxKit.player("HxMateA", "Healer", null),
                dev.testkit.gametest.hx.HxKit.player(dev.testkit.gametest.hx.HxKit.self(c), cls, null)));
        String want = cls.toUpperCase(java.util.Locale.ROOT);
        c.waitUntil("playing " + cls, mc -> want.equals(String.valueOf(Mod.staticCall("leapmenu.PartyTracker", "selfClass"))), 60);
    }

    /**
     * Livid beyond melee reach (12 blocks): an Archer's crosshair on him sends nothing, a Mage's left click is the beam
     * (a swing, no attack packet). {@code mageOnly}: Kill Only As Mage with him in reach: nothing as Archer, hits as Mage.
     */
    private static void beam(Session c, SameTick.Act act, boolean mageOnly) {
        beam(c, act, mageOnly, 0);
    }

    private static void beam(Session c, SameTick.Act act, boolean mageOnly, double sprayZ) {
        beam(c, act, mageOnly, sprayZ, false);
    }

    private static void beam(Session c, SameTick.Act act, boolean mageOnly, double sprayZ, boolean debuff) {
        beam(c, act, mageOnly, sprayZ, debuff, "Archer");
    }

    /** {@code sprayZ} non-zero: the wand in slot 2 and Livid there, with the Ice Spray switch on or ({@code debuff}) Debuff Only,
     *  playing {@code cls}. */
    private static void beam(Session c, SameTick.Act act, boolean mageOnly, double sprayZ, boolean debuff, String cls) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Livid is cheat-only");
            return;
        }
        String cfg = HxAlerts1025Cases.LIVID_CFG;
        int id = HxAlerts1025Cases.LIVID_ID_BASE;
        boolean spraying = sprayZ != 0;
        double z = spraying ? sprayZ : mageOnly ? 47.7 : 57.5;
        c.server().command("forceload add 0 40 11 64");
        c.ctx().waitTicks(10);
        c.server().command("fill 0 105 40 11 105 64 minecraft:stone");
        c.server().command("fill 0 106 40 11 112 64 minecraft:air");
        c.server().command("setblock 5 108 43 minecraft:red_wool");
        c.server().command("tp @a 4.5 106 45.5 0 0");
        java.util.function.Consumer<Packet<?>> prev = PacketTrace.tap;
        int[] wire = new int[2]; // [swings, attacks]
        java.util.List<Integer> wandUses = new java.util.ArrayList<>(); // his tick count at each use with the wand held
        SameTick st = null;
        Predicate<Packet<?>> swing = p -> p.getClass().getSimpleName().contains("Punch") || p.getClass().getSimpleName().contains("Swing");
        try (Settings set = new Settings(c).with(cfg, "Enabled", true).with(cfg, "AutoM5", true)
                .with(cfg, "M5Mid", false).with(cfg, "M5ArmorSwap", false).with(cfg, "M5Buff", false)
                .with(cfg, "M5Aim", true).with(cfg, "M5AimHead", true).with(cfg, "M5Kill", true).with(cfg, "M5Smoothing", 1)
                .with(cfg, "M5Mode", Mod.enumValue("boss.LividSolverConfig$M5Mode", debuff ? "DEBUFF_ONLY" : "FULL_AUTO"))) {
            if (spraying && !debuff) {
                set.with(cfg, "M5Spray", true);
            }
            if (mageOnly) {
                run(c, () -> Mod.call(Mod.cfg(cfg), "setM5MageOnly", true));
            }
            c.hx().give(0, SWORD);
            if (spraying) {
                c.hx().give(2, ICE);
            }
            sidebar(c, "template", "dungeon", "floor", "M5");
            c.waitUntil("in M5", mc -> "M5".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            asClass(c, cls);
            c.waitUntil("the client sees the red wool", mc -> mc.level != null
                    && mc.level.getBlockState(new BlockPos(5, 108, 43)).getBlock().getDescriptionId().endsWith("red_wool"), 200);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                net.minecraft.client.player.RemotePlayer p = new net.minecraft.client.player.RemotePlayer(mc.level,
                        new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Hockey Livid"));
                p.setId(id);
                p.setPos(4.5, 106, z);
                mc.level.addEntity(p);
                return null;
            });
            c.waitUntil("standing", mc -> mc.player.onGround(), 100);
            c.ctx().waitTicks(10);
            c.onClient(mc -> {
                PacketTrace.tap = p -> {
                    if (prev != null) prev.accept(p);
                    if (swing.test(p)) wire[0]++;
                    if (attack(p)) wire[1]++;
                    if (p instanceof ServerboundUseItemPacket && mc.player.getInventory().getSelectedSlot() == 2) wandUses.add(mc.player.tickCount);
                };
                return null;
            });
            int runs0 = c.onClient(mc -> intOf(M5, "runs"));
            int sprays0 = c.onClient(mc -> intOf(M5, "sprays"));
            c.hx().chat("[BOSS] Livid: Welcome, you've arrived right on time. I am Livid, the Master of Shadows.");
            c.waitUntil("Auto Livid started", mc -> intOf(M5, "runs") > runs0, 40);
            run(c, () -> Mod.setField(HxAlerts1025Cases.LIVID, "invulnTicks", 5));
            if (spraying && cls.equals("Mage")) {
                int ready = (int) Math.ceil(100 * c.onClient(mc -> ((Number) Mod.staticCall("leapmenu.PartyTracker", "mageCooldownMultiplier")).doubleValue()));
                c.check(ready <= 40, "the only Mage's 5 s wand is ready after " + ready + " ticks, want about 25 (nothing tested)");
                if (act != null) {
                    st = c.onClient(mc -> SameTick.start(act, 3, p -> p instanceof ServerboundSetCarriedItemPacket
                            || p instanceof ServerboundUseItemPacket, 0, 1));
                }
                c.ctx().waitTicks(130);
                int sprays = c.onClient(mc -> intOf(M5, "sprays")) - sprays0;
                java.util.List<Integer> uses = c.onClient(mc -> java.util.List.copyOf(wandUses));
                c.note("Mage, wand ready after " + ready + " ticks: sprays " + sprays + " in 130 ticks, wand uses at " + uses);
                c.check(sprays >= 3 && uses.size() >= 3, "the wand was cast " + sprays + " times in 130 ticks (" + uses.size()
                        + " uses on the wire), it is ready every " + ready);
                for (int i = 1; act == null && i < uses.size(); i++) {
                    int gap = uses.get(i) - uses.get(i - 1);
                    c.check(gap >= ready && gap <= ready + 10, "two casts " + gap + " ticks apart, the wand is ready after " + ready);
                }
                for (String f : c.scenario().flags()) {
                    c.check(f.contains("InvalidInteractTarget") && f.contains("entityId=7725"), "anticheat flagged: " + f);
                }
                if (st != null) {
                    SameTick cur = st;
                    st = null;
                    SameTick.judge(c, cur, "auto livid mage spray", SameTick.Expect.MET);
                }
                return;
            }
            c.ctx().waitTicks(100);
            if (spraying) {
                // Any class: within 7 blocks (past melee reach, so the crosshair holds no entity) one cast, beyond it none.
                int sprays = c.onClient(mc -> intOf(M5, "sprays")) - sprays0;
                int held = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
                c.note("Livid at z " + z + ": sprays " + sprays + ", held " + held);
                c.check(sprays == (z < 52 ? 1 : 0), "sprays " + sprays + " with Livid " + (z - 45.5) + " blocks out");
                c.check(debuff || held == 0, "the weapon did not come back (held " + held + ")");
                return;
            }
            c.check(wire[0] == 0 && wire[1] == 0, "an Archer " + (mageOnly ? "with Kill Only As Mage on" : "out of reach")
                    + " clicked (swings " + wire[0] + ", attacks " + wire[1] + ")");
            asClass(c, "Mage");
            if (act != null) {
                st = c.onClient(mc -> SameTick.start(act, 3, swing, 0, 1));
            }
            for (int i = 0; i < 20 && wire[0] < 4; i++) {
                if (act == SameTick.Act.TP) {
                    double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
                    c.server().command(String.format(java.util.Locale.ROOT, "tp @p %.3f %.3f %.3f ~ ~", at[0], at[1], at[2]));
                }
                c.ctx().waitTicks(10);
            }
            c.note("as Mage: swings " + wire[0] + ", attacks " + wire[1]);
            c.check(wire[0] >= 2, "the Mage did not left click Livid (swings " + wire[0] + ")");
            c.check(mageOnly ? wire[1] >= 1 : wire[1] == 0, mageOnly ? "no hit as Mage in reach" : "an attack packet beyond reach: " + wire[1]);
            c.ctx().waitTicks(10);
            for (String f : c.scenario().flags()) {
                c.check(f.contains("InvalidInteractTarget") && f.contains("entityId=7725"), "anticheat flagged: " + f);
            }
            if (st != null) {
                SameTick cur = st;
                st = null;
                SameTick.judge(c, cur, "auto livid beam", SameTick.Expect.MET);
            }
        } finally {
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                PacketTrace.tap = prev;
                if (mc.level != null && mc.level.getEntity(id) != null) {
                    mc.level.removeEntity(id, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
                }
                return null;
            });
            run(c, () -> Mod.call(Mod.cfg(cfg), "setM5MageOnly", false));
            c.hx().give(0, "minecraft:air");
            c.hx().give(2, "minecraft:air");
            c.server().command("setblock 5 108 43 minecraft:air");
            c.server().command("tp @a -419.5 151 -419.5");
            c.server().command("forceload remove 0 40 11 64");
            run(c, () -> Mod.setField("livemap.LiveMapFeature", "bossLatched", false));
            dungeon(c);
        }
    }

    /** An entity attack on the wire: ServerboundAttackPacket on 26.3, an interact packet on 26.2. */
    private static boolean attack(Packet<?> p) {
        String n = p.getClass().getSimpleName();
        return n.equals("ServerboundAttackPacket") || p instanceof ServerboundInteractPacket;
    }

    private static boolean release(Packet<?> p) {
        return p instanceof ServerboundPlayerActionPacket a
                && a.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM;
    }

    private static int intOf(String cls, String method) {
        return ((Number) Mod.staticCall(cls, method)).intValue();
    }

    // ---- Storm Bow ------------------------------------------------------------------------------------------------

    /** {@code keep}: he scrolls to slot 6 between the release and the Terminator swap: no swap, he stays there. */
    private static void stormRelease(Session c, boolean keep) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Storm Bow is cheat-only");
            return;
        }
        boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        java.util.function.Consumer<Packet<?>> prev = PacketTrace.tap;
        int[] wire = new int[2]; // [releases, carried=2 after a release]
        SameTick pick = null;
        try (Settings set = new Settings(c).with(F7, "StormBow", true).with(F7, "StormBowTerminator", true)
                .with(F7, "StormBowWalk", true).with(F7, "StormBowWalkTicks", 6)
                .with(F7, "StormBowReleaseTicks", 34.25f)) {
            run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", false));
            c.hx().give(1, LB);
            c.hx().give(2, TERM);
            c.hx().give(7, "minecraft:arrow"); // one: with a second the Terminator would draw and slow his walk
            c.server().command("fill ~-3 ~-1 ~-3 ~3 ~-1 ~12 minecraft:stone");
            c.server().command("fill ~-3 ~ ~-3 ~3 ~3 ~12 minecraft:air");
            int r0 = c.onClient(mc -> intOf(STORM, "releases"));
            int s0 = c.onClient(mc -> intOf(STORM, "swaps"));
            double[] start = c.onClient(mc -> {
                mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(-mc.player.getYRot()));
                mc.player.setXRot(-10f);
                mc.player.getInventory().setSelectedSlot(1);
                return new double[]{mc.player.getX(), mc.player.getZ()};
            });
            c.ctx().waitTicks(3);
            c.onClient(mc -> {
                PacketTrace.tap = p -> {
                    if (prev != null) prev.accept(p);
                    if (release(p)) wire[0]++;
                    if (p instanceof ServerboundSetCarriedItemPacket h && h.getSlot() == 2 && wire[0] > 0) wire[1]++;
                };
                mc.options.keyUse.setDown(true);
                return null;
            });
            if (keep) {
                pick = c.onClient(mc -> SameTick.start(SameTick.Act.SWAP, 1, HxStormM51111Cases::release, 1, 5)
                        .armedBy(() -> intOf(STORM, "releases") > r0));
                pick.allow(1);
            }
            c.waitUntil("Storm Bow released the Last Breath", mc -> intOf(STORM, "releases") > r0, 120);
            int charge = c.onClient(mc -> intOf(STORM, "lastReleaseCharge"));
            if (keep) {
                c.ctx().waitTicks(30);
                int slot = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
                int swaps = c.onClient(mc -> intOf(STORM, "swaps")) - s0;
                c.note("his scroll x" + pick.done() + " after the release: " + swaps + " Terminator swap(s), ends on slot " + (slot + 1));
                c.check(pick.done() == 1, "he never scrolled (nothing tested)");
                c.check(slot == 5 && swaps == 0, "he picked slot 6 and ends on slot " + (slot + 1) + " (" + swaps + " swap(s))");
                return;
            }
            c.waitUntil("the Terminator swap", mc -> intOf(STORM, "swaps") > s0, 40);
            c.ctx().waitTicks(12);
            c.onClient(mc -> {
                mc.options.keyUse.setDown(false);
                return null;
            });
            double[] end = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getZ()});
            boolean fwd = c.onClient(mc -> mc.options.keyUp.isDown());
            int held = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
            double moved = Math.hypot(end[0] - start[0], end[1] - start[1]);
            c.note("released at charge " + charge + "; wire releases " + wire[0] + ", set_carried 2 after it " + wire[1]
                    + "; walked " + String.format(java.util.Locale.ROOT, "%.2f", moved) + " blocks; held slot " + held);
            c.check(charge == 35, "released at charge tick " + charge + ", want 35 (34.25 rounds up)");
            c.check(wire[0] >= 1, "no RELEASE_USE_ITEM reached the wire (the feature did not act)");
            c.check(wire[1] >= 1, "the Terminator swap never reached the wire");
            c.check(held == 2, "held slot is " + held + ", want the Terminator in 2");
            c.check(moved > 0.5, "Walk After Release did not move him (" + moved + " blocks)");
            c.check(!fwd, "the forward key is still held after the walk");
        } finally {
            SameTick p = pick;
            c.onClient(mc -> {
                if (p != null) {
                    p.close();
                }
                PacketTrace.tap = prev;
                mc.options.keyUse.setDown(false);
                Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas);
                return null;
            });
            for (int s : new int[]{1, 2, 7}) {
                c.hx().give(s, "minecraft:air");
            }
        }
    }

    private static void stormSame(Session c, SameTick.Act act) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Storm Bow is cheat-only");
            return;
        }
        boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        SameTick st = null;
        try (Settings set = new Settings(c).with(F7, "StormBow", true).with(F7, "StormBowTerminator", false)
                .with(F7, "StormBowWalk", false).with(F7, "StormBowReleaseTicks", 20f)) {
            run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", false));
            c.hx().give(1, LB);
            c.hx().give(3, LB);
            c.hx().give(7, "minecraft:arrow 64"); // he picks his arrows up again only where he stands close to the stone
            double[] at = c.onClient(mc -> {
                mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(-mc.player.getYRot()));
                mc.player.setXRot(0f);
                mc.player.getInventory().setSelectedSlot(1);
                return new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()};
            });
            // A block under the crosshair for his left click (a dig while not drawing).
            c.server().command(String.format(java.util.Locale.ROOT, "setblock %d %d %d minecraft:stone",
                    (int) Math.floor(at[0]), (int) Math.floor(at[1]) + 1, (int) Math.floor(at[2]) + 2));
            String tp = String.format(java.util.Locale.ROOT, "tp @p %.3f %.3f %.3f 0 0", at[0], at[1], at[2]);
            int r0 = c.onClient(mc -> intOf(STORM, "releases"));
            c.ctx().waitTicks(3);
            st = c.onClient(mc -> {
                mc.options.keyUse.setDown(true);
                // A slot change ends a draw (the server stops the use and tells the client), so his swaps are
                // spaced past one 20-tick draw; every 3 ticks no draw would ever reach its release.
                if (act != SameTick.Act.SWAP) {
                    return SameTick.start(act, 3, HxStormM51111Cases::release, 1, 3);
                }
                // A slot change ends a draw, so his scroll goes only in the gap before a release (20 ticks drawn).
                return SameTick.start(act, Integer.MAX_VALUE, HxStormM51111Cases::release, 1, 3)
                        .forceWhen(() -> mc.player.isUsingItem() && mc.player.getTicksUsingItem() >= 20);
            });
            int rounds = act == SameTick.Act.SWAP ? 18 : 12;
            for (int i = 0; i < rounds; i++) {
                if (act == SameTick.Act.TP) {
                    c.server().command(tp);
                }
                c.ctx().waitTicks(10);
            }
            SameTick cur = st;
            st = null;
            c.onClient(mc -> {
                mc.options.keyUse.setDown(false);
                return null;
            });
            int releases = c.onClient(mc -> intOf(STORM, "releases")) - r0;
            int deferred = c.onClient(mc -> intOf(STORM, "deferred"));
            int arrows = c.onClient(mc -> mc.player.getInventory().countItem(net.minecraft.world.item.Items.ARROW));
            c.note("Storm Bow releases " + releases + ", deferred (total) " + deferred + ", arrows left " + arrows);
            c.check(arrows > 0, "no arrow left, so the bow could not draw again (" + releases + " release(s))");
            c.check(releases >= 2, "Storm Bow released " + releases + " times in " + rounds * 10 + " ticks (the feature barely acted)");
            SameTick.judge(c, cur, "storm bow", SameTick.Expect.MET);
            c.check(cur.playerAfterFeature() == 0, "his packet went after the release in one server tick ("
                    + cur.report() + ")");
        } finally {
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                mc.options.keyUse.setDown(false);
                Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas);
                return null;
            });
            for (int s : new int[]{1, 3, 7}) {
                c.hx().give(s, "minecraft:air");
            }
        }
    }

    // ---- Auto M5 ----------------------------------------------------------------------------------------------------

    private static void m5(Session c, SameTick.Act act) {
        m5(c, act, "M5", false, false);
    }

    /** {@code debuff}: Debuff Only, the Ice Spray Wand in slot 2 is all it may use; {@code key}: his W press at the welcome line. */
    private static void m5(Session c, SameTick.Act act, String floor, boolean debuff, boolean key) {
        m5(c, act, floor, debuff, key, false);
    }

    /** {@code respawn}: the real Livid entity is replaced by a new one (same name, new id) mid-fight; the run must go on. */
    private static void m5(Session c, SameTick.Act act, String floor, boolean debuff, boolean key, boolean respawn) {
        m5(c, act, floor, debuff, key, respawn, 0);
    }

    /** {@code far}: 1 = he starts 35 blocks from the built-in mid spot (5, 70, 42; the arena is built around it) (past the normal 24-block search) and must walk there; 2 = the way there has a 12-block gap, so the run says so in chat and fights from where he stands. */
    private static void m5(Session c, SameTick.Act act, String floor, boolean debuff, boolean key, boolean respawn, int far) {
        m5(c, act, floor, debuff, key, respawn, far, 0);
    }

    /** Set while {@link #stopSlotBack} runs: the fight is stopped with Escape once the wand is out. */
    private static boolean stopCase;
    private static SameTick.Act stopAct;

    private static void stopSlotBack(Session c, SameTick.Act act) {
        stopCase = true;
        stopAct = act;
        try {
            m5(c, null, "M5", true, false);
        } finally {
            stopCase = false;
            stopAct = null;
        }
    }

    /** Set while {@link #keepSlot} runs: he presses hotbar key 2 while the Ragnarock channels, and fights on with that sword. */
    private static boolean keepCase;

    private static void keepSlot(Session c) {
        keepCase = true;
        try {
            m5(c, null);
        } finally {
            keepCase = false;
        }
    }

    private static void spray(Session c, SameTick.Act act, int spray) {
        m5(c, act, "M5", false, false, false, 0, spray);
    }

    /** {@code spray}: Full Auto's Ice Spray switch; 0 off, 1 on with the wand in slot 2, 2 on with no wand. */
    private static void m5(Session c, SameTick.Act act, String floor, boolean debuff, boolean key, boolean respawn, int far, int spray) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto M5 is cheat-only");
            return;
        }
        String lividCls = HxAlerts1025Cases.LIVID;
        String cfg = HxAlerts1025Cases.LIVID_CFG;
        int base = HxAlerts1025Cases.LIVID_ID_BASE;
        String[] names = HxAlerts1025Cases.LIVIDS;
        double[][] spots = HxAlerts1025Cases.LIVID_AT;
        // The real room's level: floor 69, feet 70, mid 5, 70, 42. Natural terrain is cut away 4 blocks around so the
        // only way on foot is the arena floor.
        int zMax = far > 0 ? 82 : 48;
        c.server().command("forceload add -4 28 17 " + (zMax + 4));
        c.ctx().waitTicks(10);
        c.server().command("fill -3 63 28 16 78 " + (zMax + 4) + " minecraft:air");
        c.server().command("fill 1 69 32 12 69 " + zMax + " minecraft:stone");
        if (far >= 2) {
            c.server().command("fill 1 69 52 12 69 63 minecraft:air");
        }
        c.server().command("setblock 5 108 43 minecraft:red_wool");
        c.server().command(far > 0 ? "tp @a 5.5 70 42.5 180 0" : debuff ? "tp @a 5.5 70 42.5 0 0" : "tp @a 2.5 70 37.5 0 0");
        java.util.List<String> inTrace = new java.util.ArrayList<>();
        java.util.function.Consumer<Packet<?>> prevIn = PacketTrace.inTap;
        c.onClient(mc -> {
            PacketTrace.inTap = p -> {
                String n = p.getClass().getSimpleName();
                if ((n.contains("PlayerPosition") || n.contains("Respawn") || n.contains("Teleport") || (n.contains("SystemChat") && p.toString().contains("Simulation")))) {
                    if (inTrace.size() >= 400) inTrace.remove(0);
                    inTrace.add((mc.player == null ? -1 : mc.player.tickCount) + " < " + n + " " + (n.contains("SystemChat") ? "SIMFLAG" : p));
                }
            };
            return null;
        });
        SameTick st = null;
        java.util.function.Consumer<Packet<?>> prev = PacketTrace.tap;
        java.util.List<String> trace = new java.util.ArrayList<>();
        int[] wire = new int[3]; // [attacks, rag uses (held slot 3), set_carried 3]
        int[] ice = new int[3]; // [uses with the wand held, swaps to it, attacks with it held]
        try (Settings set = new Settings(c).with(cfg, "Enabled", true).with(cfg, "AutoM5", true)
                .with(cfg, "M5Mid", true).with(cfg, "M5ArmorSwap", false).with(cfg, "M5Buff", true)
                .with(cfg, "M5Aim", true).with(cfg, "M5AimHead", true).with(cfg, "M5Kill", true)
                .with(cfg, "M5Smoothing", 1).with(cfg, "M5Spray", spray > 0)
                .with(cfg, "M5Mode", Mod.enumValue("boss.LividSolverConfig$M5Mode", debuff ? "DEBUFF_ONLY" : "FULL_AUTO"))) {
            c.hx().give(0, SWORD);
            c.hx().give(1, SWORD);
            c.hx().give(3, RAG);
            if (spray != 2) {
                c.hx().give(2, ICE);
            }
            sidebar(c, "template", "dungeon", "floor", floor);
            c.waitUntil("in " + floor, mc -> floor.equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            c.waitUntil("the client sees the red wool", mc -> mc.level != null
                    && mc.level.getBlockState(new BlockPos(5, 108, 43)).getBlock().getDescriptionId().endsWith("red_wool"), 200);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                for (int i = 0; i < names.length; i++) {
                    net.minecraft.client.player.RemotePlayer p = new net.minecraft.client.player.RemotePlayer(mc.level,
                            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), names[i]));
                    p.setId(base + i);
                    p.setPos(spots[i][0] + 1, 70, spots[i][1] - 8);
                    mc.level.addEntity(p);
                }
                return null;
            });
            if (far > 0) {
                // The far end is only sent to the client once he is near; teleporting there first made him fall client-side (Simulation).
                c.waitUntil("the client sees the far floor", mc -> mc.level != null
                        && !mc.level.getBlockState(new BlockPos(5, 69, 80)).isAir(), 200);
                // A far teleport while he is still landing from the first one reads as GroundSpoof in the setup.
                c.waitUntil("standing at mid first", mc -> mc.player.onGround() && Math.abs(mc.player.getZ() - 42.5) < 0.1, 100);
                c.ctx().waitTicks(5);
                c.server().command("tp @a 5.5 70 77.5 180 0");
                c.ctx().waitTicks(10);
            }
            if (far >= 2) {
                c.waitUntil("the client sees the gap", mc -> mc.level != null
                        && mc.level.getBlockState(new BlockPos(6, 69, 57)).isAir(), 200);
            }
            c.waitUntil("the solver names Hockey Livid", mc -> "Hockey Livid".equals(Mod.staticCall(lividCls, "currentLividName")), 100);
            // The previous case ends with a far teleport out of the arena; let him land and stand before the run
            // starts, as he would on entering the boss room (a walk begun in the tick after a teleport read as a
            // setup flag, not the feature).
            c.waitUntil("standing in the arena", mc -> mc.player.onGround() && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-6, 100);
            c.ctx().waitTicks(10);
            int runs0 = c.onClient(mc -> intOf(M5, "runs"));
            int walks0 = c.onClient(mc -> intOf(M5, "walks"));
            int hits0 = c.onClient(mc -> intOf(M5, "hits"));
            int casts0 = c.onClient(mc -> intOf(M5, "casts"));
            int sprays0 = c.onClient(mc -> intOf(M5, "sprays"));
            int castSlot = debuff ? 2 : 3;
            // With his own attacks in the case, an attack packet cannot be told apart by type, so the feature's
            // marker there is the Ragnarock cast and its swaps; the hits still count on the wire.
            // With the spray, his action goes once, right behind the first swap to the wand (hotbar key then use, as vanilla
            // orders them); a swap of his takes the wand away, and it must come out again.
            java.util.concurrent.atomic.AtomicBoolean first = new java.util.concurrent.atomic.AtomicBoolean(true);
            Predicate<Packet<?>> feature = spray > 0
                    ? p -> p instanceof ServerboundSetCarriedItemPacket h && h.getSlot() == 2 && first.getAndSet(false)
                    : act == SameTick.Act.ATTACK
                    ? p -> p instanceof ServerboundUseItemPacket || p instanceof ServerboundSetCarriedItemPacket
                    : p -> attack(p) || (p instanceof ServerboundSetCarriedItemPacket h && h.getSlot() == (debuff ? 2 : 3));
            c.onClient(mc -> {
                PacketTrace.tap = p -> {
                    if (prev != null) prev.accept(p);
                    if (attack(p)) wire[0]++;
                    if (trace.size() < 120 && !(p instanceof net.minecraft.network.protocol.common.ServerboundKeepAlivePacket)) trace.add(mc.player.tickCount + " > " + p.getClass().getSimpleName() + (p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket m ? String.format(java.util.Locale.ROOT, " %.3f %.3f %.3f g=%b", m.getX(0), m.getY(0), m.getZ(0), m.isOnGround()) : p instanceof net.minecraft.network.protocol.game.ServerboundPlayerInputPacket ? " " + p : ""));
                    if (p instanceof ServerboundUseItemPacket && mc.player.getInventory().getSelectedSlot() == castSlot) wire[1]++;
                    if (p instanceof ServerboundSetCarriedItemPacket h && h.getSlot() == castSlot) wire[2]++;
                    if (mc.player.getInventory().getSelectedSlot() == 2) {
                        if (p instanceof ServerboundUseItemPacket) ice[0]++;
                        if (p instanceof ServerboundSetCarriedItemPacket) ice[1]++;
                        if (attack(p)) ice[2]++;
                    }
                };
                return null;
            });
            long chatMark = dev.testkit.gametest.LogTap.mark();
            c.hx().chat("[BOSS] Livid: Welcome, you've arrived right on time. I am Livid, the Master of Shadows.");
            c.waitUntil("Auto M5 started", mc -> intOf(M5, "runs") > runs0, 40);
            run(c, () -> Mod.setField(lividCls, "invulnTicks", 90));
            if (far == 3) {
                // The arena arrives after the welcome line: the walk is planned again and goes.
                c.ctx().waitTicks(30);
                c.server().command("fill 1 69 52 12 69 63 minecraft:stone");
            }
            if (far == 2) {
                c.ctx().waitTicks(150);
                boolean said = dev.testkit.gametest.LogTap.since(chatMark).stream()
                        .anyMatch(l -> l.contains("no way on foot to mid, fighting from here"));
                c.check(said, "no chat line said there was no way to mid");
                c.check(!"WALK".equals(c.onClient(mc -> (String) Mod.staticCall(M5, "phaseName"))), "he started a walk with no way");
                c.check(!"IDLE".equals(c.onClient(mc -> (String) Mod.staticCall(M5, "phaseName"))), "the run did not carry on");
                c.ctx().waitTicks(10);
                for (String f : c.scenario().flags()) {
                    c.check(f.contains("InvalidInteractTarget") && f.contains("entityId=7725"), "anticheat flagged: " + f);
                }
                return;
            }
            if (key) {
                c.waitUntil("walking to mid", mc -> "WALK".equals(Mod.staticCall(M5, "phaseName")), 20);
                c.onClient(mc -> Mod.staticCall("macrostop.MacroStop", "onPress", 87, "W", true, false));
                c.ctx().waitTicks(2);
                c.check(!"IDLE".equals(c.onClient(mc -> (String) Mod.staticCall(M5, "phaseName")))
                        && !"DONE".equals(c.onClient(mc -> (String) Mod.staticCall(M5, "phaseName"))),
                        "his movement key ended the whole run");
            }
            if (respawn) {
                c.waitUntil("the first hit", mc -> intOf(M5, "hits") > hits0, 400);
                c.onClient(mc -> {
                    mc.level.removeEntity(base, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
                    return null;
                });
                c.ctx().waitTicks(3);
                c.onClient(mc -> {
                    net.minecraft.client.player.RemotePlayer p = new net.minecraft.client.player.RemotePlayer(mc.level,
                            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), names[0]));
                    p.setId(base + 10);
                    p.setPos(spots[0][0] + 1, 70, spots[0][1] - 8);
                    mc.level.addEntity(p);
                    return null;
                });
                c.ctx().waitTicks(15);
                c.check(!"DONE".equals(c.onClient(mc -> (String) Mod.staticCall(M5, "phaseName"))),
                        "Auto Livid ended (Livid gone) when the real Livid entity was replaced");
            }
            if (keepCase) {
                c.waitUntil("the Ragnarock cast and in hand", mc -> "BACK".equals(Mod.staticCall(M5, "phaseName"))
                        && mc.player.getInventory().getSelectedSlot() == 3, 400);
                c.onClient(mc -> {
                    net.minecraft.client.KeyMapping.click(mc.options.keyHotbarSlots[1].getDefaultKey());
                    return null;
                });
            }
            if (act == SameTick.Act.ATTACK) {
                // His sprinting hit on a Livid the server never sent slows him on the client only (Simulation); on
                // Hypixel the server knows the Livid and slows him too. So his clicks start once the walk is over.
                // Arrived too: still and not sprinting is also true before the walk starts, and his click then lands mid-sprint.
                c.waitUntil("walk to mid over", mc -> (debuff || key || Math.hypot(mc.player.getX() - 5.5, mc.player.getZ() - 42.5) < 2.5)
                        && !mc.player.isSprinting()
                        && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-4, 100);
            }
            if (act != null) {
                // Debuff Only acts in one server tick, so there his use or scroll goes right behind it.
                boolean behind = spray > 0 || debuff && (act == SameTick.Act.USE || act == SameTick.Act.SWAP);
                st = c.onClient(mc -> behind ? SameTick.start(act, 1, feature, 0, 1).behindFeature()
                        : SameTick.start(act, 3, feature, 0, 1));
                if (debuff && act == SameTick.Act.SWAP) {
                    st.allow(1); // one scroll: one behind every select of the mod's would keep the wand from ever being used
                }
            }
            for (int i = 0; i < 30 && c.onClient(mc -> debuff ? intOf(M5, "sprays") - sprays0 < 1
                    : intOf(M5, "hits") - hits0 < 3 || spray == 1 && intOf(M5, "sprays") == sprays0); i++) {
                if (act == SameTick.Act.TP && "FIGHT".equals(c.onClient(mc -> Mod.staticCall(M5, "phaseName")))) {
                    double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
                    c.server().command(String.format(java.util.Locale.ROOT, "tp @p %.3f %.3f %.3f ~ ~", at[0], at[1], at[2]));
                }
                c.ctx().waitTicks(10);
            }
            if (stopCase) {
                int out = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
                c.check(out == 2, "the wand was not in hand before the stop (held " + out + ", nothing tested)");
                SameTick.Act sa = stopAct;
                SameTick sst = sa == null ? null : c.onClient(mc -> SameTick.start(sa, 1,
                        p -> p instanceof ServerboundSetCarriedItemPacket h && h.getSlot() == 0, 0, 1));
                c.onClient(mc -> Mod.staticCall("macrostop.MacroStop", "onPress", 256, "Escape", false, false));
                try {
                    c.waitUntil("the sword back in hand after Escape stopped the run",
                            mc -> mc.player.getInventory().getSelectedSlot() == 0, 60);
                } catch (AssertionError e) {
                    if (sst != null) {
                        c.onClient(mc -> {
                            sst.close();
                            return null;
                        });
                    }
                    throw e;
                }
                c.check("DONE".equals(c.onClient(mc -> (String) Mod.staticCall(M5, "phaseName"))), "Escape did not end the run");
                if (sst != null) {
                    SameTick.judge(c, sst, "auto livid stop", SameTick.Expect.SHARE);
                }
            }
            String phase = c.onClient(mc -> (String) Mod.staticCall(M5, "phaseName"));
            int hits = c.onClient(mc -> intOf(M5, "hits")) - hits0;
            int casts = c.onClient(mc -> intOf(M5, "casts")) - casts0;
            double[] pos = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getZ(), mc.player.getXRot()});
            int held = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
            double fromMid = Math.hypot(pos[0] - 5.5, pos[1] - 42.5);
            if (far == 1 || far == 3) {
                c.check(c.onClient(mc -> intOf(M5, "walks")) > walks0, "he never started the walk to a mid spot 35 blocks away");
            }
            c.note("phase " + phase + "; hits " + hits + ", casts " + casts + "; wire attacks " + wire[0] + ", rag uses "
                    + wire[1] + ", swaps to rag " + wire[2] + "; " + String.format(java.util.Locale.ROOT,
                    "%.2f from mid, pitch %.1f", fromMid, pos[2]) + "; held " + held);
            if (debuff) {
                int sprays = c.onClient(mc -> intOf(M5, "sprays")) - sprays0;
                c.check(sprays >= 1 && wire[1] >= 1 && wire[2] >= 1, "the Ice Spray did not reach the wire (sprays "
                        + sprays + ", uses " + wire[1] + ", swaps " + wire[2] + ")");
                c.check(hits == 0 && casts == 0 && (act == SameTick.Act.ATTACK || wire[0] == 0),
                        "Debuff Only did more than spray (hits " + hits + ", rag casts " + casts + ", attacks " + wire[0] + ")");
            } else {
                int sprays = c.onClient(mc -> intOf(M5, "sprays")) - sprays0;
                c.note("sprays " + sprays + ", wire wand uses " + ice[0] + ", swaps to wand " + ice[1] + ", attacks with wand " + ice[2]);
                c.check(ice[2] == 0, "a hit went with the wand in hand");
                if (spray == 1) {
                    // Once per cooldown, and the fight goes on with the weapon (held 0 is checked below).
                    c.check(sprays == 1 && ice[0] >= 1 && ice[1] >= 1, "want one Ice Spray on the wire");
                    if (act != SameTick.Act.USE) {
                        c.check(ice[0] == 1, "the wand was used " + ice[0] + " times");
                    }
                } else {
                    c.check(sprays == 0 && ice[0] == 0 && ice[1] == 0, "the wand was touched with " + (spray == 0 ? "the switch off" : "no wand"));
                }
                if (spray == 2) {
                    long said = dev.testkit.gametest.LogTap.since(chatMark).stream()
                            .filter(l -> l.contains("No Ice Spray Wand in the hotbar")).count();
                    c.check(said == 1, "want one missing-wand message, got " + said);
                }
                c.check(casts == 1 && wire[1] >= 1 && wire[2] >= 1, "the Ragnarock cast did not reach the wire (casts "
                        + casts + ", uses " + wire[1] + ", swaps " + wire[2] + ")");
                c.check(key || hits >= 1 && wire[0] >= hits, "no hit on the real Livid reached the wire (hits " + hits + ", wire " + wire[0] + ")");
            }
            c.check(pos[2] >= -90 && pos[2] <= 90, "pitch out of range: " + pos[2]);
            if (act != SameTick.Act.SWAP && !debuff && !key) {
                c.check(held == (keepCase ? 1 : 0), "held slot is " + held + (keepCase ? ", want the 1 he picked" : ", want the sword back in 0"));
                c.check(fromMid < 2.5, "he did not walk to mid (" + fromMid + " blocks off)");
            }
            // The Livids are client-side players the server never sent, so experimental Grim flags each hit on one as
            // InvalidInteractTarget; any other flag fails the case.
            c.ctx().waitTicks(10);
            for (String f : c.scenario().flags()) {
                c.check(f.contains("InvalidInteractTarget") && f.contains("entityId=7725"), "anticheat flagged: " + f + " | trace " + String.join(" ; ", trace.subList(0, Math.min(40, trace.size()))) + " | in " + String.join(" ; ", inTrace.subList(Math.max(0, inTrace.size() - 60), inTrace.size())));
            }
            if (st != null) {
                SameTick cur = st;
                st = null;
                SameTick.judge(c, cur, "auto m5", spray > 0 ? SameTick.Expect.SHARE : SameTick.Expect.MET);
            }
        } finally {
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                PacketTrace.tap = prev;
                PacketTrace.inTap = prevIn;
                for (int i = 0; i < names.length; i++) {
                    if (mc.level != null && mc.level.getEntity(base + i) != null) {
                        mc.level.removeEntity(base + i, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
                    }
                }
                if (mc.level != null && mc.level.getEntity(base + 10) != null) {
                    mc.level.removeEntity(base + 10, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
                }
                return null;
            });
            for (int s : new int[]{0, 1, 2, 3}) {
                c.hx().give(s, "minecraft:air");
            }
            c.server().command("setblock 5 108 43 minecraft:air");
            c.server().command("tp @a -419.5 151 -419.5");
            c.server().command("forceload remove -4 28 17 86");
            run(c, () -> Mod.setField("livemap.LiveMapFeature", "bossLatched", false));
            dungeon(c);
        }
    }
}
