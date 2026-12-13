package dev.testkit.gametest.boss;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.level.block.LeverBlock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * leveraura-allp3-1130 (killer560 2026-11-30: "Should Lever Aura handle every P3 lever (S1-S4)?" - "Yes, all P3 levers"), on
 * the Grim test server (run on default AND experimental Grim). Each lever is built at its real coordinates (floor lever on a
 * stone pad, a "Not Activated" stand above it) and Lever Aura's P3 Levers is the only thing that clicks:
 * <ul>
 *   <li>1130-leverall-grim: all eight levers (S1 to S4), one at a time; S1's last objective and gate line are sent first, as Hypixel sends them before S2 opens. Each flips on the server, with exactly one use_item_on on the wire for it, and
 *       GrimAC says nothing.</li>
 *   <li>1130-leverall-same-&lt;act&gt;: S3's west lever with his own use / container click / attack / hotbar swap landing in
 *       the aura's ticks (SameTick: the packet of both in one tick, none flagged).</li>
 * </ul>
 */
final class LeverAllP3Cases {

    private static final String CFG = BossAuraTurnCases.LEVER_CONFIG;
    private static final BlockPos[] LEVERS = {
            new BlockPos(106, 124, 113), new BlockPos(94, 124, 113), new BlockPos(27, 124, 127), new BlockPos(23, 132, 138),
            new BlockPos(2, 122, 55), new BlockPos(14, 122, 55), new BlockPos(84, 121, 34), new BlockPos(86, 128, 46)};

    private LeverAllP3Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            for (String n : new String[] {"1130-leverall-grim", "1202-leverall-storm-early", "1202-leverall-s2-open",
                    "1130-leverall-same-use", "1130-leverall-same-open_click", "1130-leverall-same-attack", "1130-leverall-same-swap"}) {
                s.test(n, c -> dev.testkit.gametest.Scenario.skipped(n, "legit jar (Lever Aura is cheat-only)"));
            }
            return;
        }
        s.test("1130-leverall-grim", LeverAllP3Cases::all);
        s.test("1202-leverall-storm-early", LeverAllP3Cases::storm);
        s.test("1202-leverall-s2-open", LeverAllP3Cases::s2Open);
        s.test("1130-leverall-same-use", c -> same(c, SameTick.Act.USE));
        s.test("1130-leverall-same-open_click", c -> same(c, SameTick.Act.OPEN_CLICK));
        s.test("1130-leverall-same-attack", c -> same(c, SameTick.Act.ATTACK));
        s.test("1130-leverall-same-swap", c -> same(c, SameTick.Act.SWAP));
    }

    /** A stone pad, air above, the floor lever and its stand: the lever as the P3 arena has it. */
    private static void build(Session c, BlockPos p) {
        c.server().command("forceload add " + (p.getX() - 4) + " " + (p.getZ() - 4) + " " + (p.getX() + 4) + " " + (p.getZ() + 4));
        c.server().sync(20);
        c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", p.getX() - 4, p.getY() - 1, p.getZ() - 4,
                p.getX() + 4, p.getY() - 1, p.getZ() + 4));
        c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", p.getX() - 4, p.getY(), p.getZ() - 4,
                p.getX() + 4, p.getY() + 4, p.getZ() + 4));
        c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:lever[face=floor,facing=north,powered=false]");
        c.server().command("kill @e[type=armor_stand,x=" + p.getX() + ",y=" + (p.getY() + 1) + ",z=" + p.getZ() + ",distance=..3]");
        c.server().command(String.format(Locale.ROOT, "summon armor_stand %.1f %d %.1f {NoGravity:1b,Invisible:1b,CustomName:\"Not Activated\",CustomNameVisible:1b}",
                p.getX() + 0.5, p.getY() + 1, p.getZ() + 0.5));
    }

    private static void unbuild(Session c, BlockPos p) {
        c.server().command("kill @e[type=armor_stand,x=" + p.getX() + ",y=" + (p.getY() + 1) + ",z=" + p.getZ() + ",distance=..3]");
        c.server().command("kill @e[type=zombie,tag=leverall]");
        c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", p.getX() - 4, p.getY() - 1, p.getZ() - 4,
                p.getX() + 4, p.getY() + 4, p.getZ() + 4));
        c.server().command("forceload remove " + (p.getX() - 4) + " " + (p.getZ() - 4) + " " + (p.getX() + 4) + " " + (p.getZ() + 4));
    }

    private static void f7(Session c) {
        c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
        c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
        LeverBest1112Cases.newRun(c);
    }

    private static void config(Session c, List<AutoCloseable> undo) {
        LeverBest1112Cases.quiet(c, undo);
        undo.add(c.onClient(mc -> Mod.with(CFG, "SectionLevers", true)));
        undo.add(c.onClient(mc -> Mod.with(CFG, "SectionLeversEarly", false)));
        undo.add(c.onClient(mc -> Mod.with(CFG, "Range", 4.5)));
        undo.add(c.onClient(mc -> Mod.with(CFG, "CooldownMs", 50)));
        undo.add(c.onClient(mc -> Mod.with(CFG, "ChatFeedback", false)));
    }

    private static boolean powered(Session c, BlockPos p) {
        return c.onClient(mc -> mc.level.getBlockState(p).getBlock() instanceof LeverBlock
                && mc.level.getBlockState(p).getValue(LeverBlock.POWERED));
    }

    private static void standBy(Session c, BlockPos p) {
        LeverBest1112Cases.standAt(c, p.getX() - 1.5, p.getY(), p.getZ() + 0.5, 90f, 0f);
        c.waitUntil("the lever and its stand on the client " + p.toShortString(), mc -> mc.level.getBlockState(p).getBlock() instanceof LeverBlock
                && !mc.level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class,
                new net.minecraft.world.phys.AABB(p.above()).inflate(1.5)).isEmpty(), 100);
    }

    /** What Hypixel said before S2 opened: S1's last objective and its gate, so the tracker reads S2 as a real run's does. */
    private static void s1Done(Session c) {
        c.server().command("tellraw @a \"Tester activated a terminal! (7/7)\"");
        c.server().command("tellraw @a \"The gate has been destroyed!\"");
        c.waitUntil("the P3 tracker at section 2", mc -> ((Number) Mod.staticCall("leveraura.P3SectionTracker", "section")).intValue() == 2, 100);
    }

    private static int uses(BlockPos p) {
        return (int) WireCapture.snapshot().stream().map(WireCapture.Sent::text).filter(w -> w.startsWith("use_item_on " + p.toShortString())).count();
    }

    /**
     * Storm (killer560 plays Healer and stands at the S2 lights device before P3 starts): no Goldor line, no section chat, the
     * tracker on S1, he stands beside S2's low lever with Lever Aura on and "S2 Levers Early" OFF. No click may go out. The same spot
     * with the early option ON is the control: the aura is in range and on, so it clicks (reason "(early)").
     */
    private static void storm(Session c) throws Exception {
        BlockPos p = LEVERS[2];
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            build(c, p);
            c.hx().give(4, "minecraft:stick");
            standBy(c, p);
            f7(c);
            config(c, undo);
            c.waitUntil("the tracker back on S1 after Goldor's opening line", mc -> ((Number) Mod.staticCall("leveraura.P3SectionTracker", "section")).intValue() == 1, 100);
            int section = c.onClient(mc -> ((Number) Mod.staticCall("leveraura.P3SectionTracker", "section")).intValue());
            c.check(section == 1, "the tracker is not on S1 before P3 (section " + section + ")");
            int flags0 = c.scenario().flags().size();
            long mark = LogTap.mark();
            WireCapture.describe = LeverBest1112Cases::describe;
            WireCapture.start();
            c.onClient(mc -> {
                Mod.set(CFG, "setEnabled", true);
                return null;
            });
            c.ctx().waitTicks(60);
            c.check(!powered(c, p), "Lever Aura flicked S2's lever before P3 with the early option OFF");
            c.check(uses(p) == 0, "a use_item_on went to S2's lever before P3 with the early option OFF: " + uses(p));
            c.check(LogTap.since(mark).stream().noneMatch(l -> l.contains("[LeverAura] flick sent")), "a Lever Aura flick line before P3, early OFF");
            c.onClient(mc -> {
                Mod.set(CFG, "setSectionLeversEarly", true);
                return null;
            });
            c.waitUntil("the early flick (control)", mc -> mc.level.getBlockState(p).getBlock() instanceof LeverBlock
                    && mc.level.getBlockState(p).getValue(LeverBlock.POWERED), 200);
            c.ctx().waitTicks(8);
            WireCapture.stop();
            c.check(LogTap.since(mark).stream().anyMatch(l -> l.contains("[LeverAura] flick sent") && l.contains("(early)")),
                    "the control flick has no early reason line (the aura did not act)");
            c.check(uses(p) == 1, "control: " + uses(p) + " use_item_on on the wire, want 1");
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged: " + c.scenario().flags().subList(flags0, c.scenario().flags().size()));
        } finally {
            finishCase(c, undo, p);
        }
    }

    /** P3 S2 active (S1 done, gate destroyed): the early option OFF and the aura clicks the S2 lever, once, with no early reason. */
    private static void s2Open(Session c) throws Exception {
        BlockPos p = LEVERS[2];
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            build(c, p);
            c.hx().give(4, "minecraft:stick");
            standBy(c, p);
            f7(c);
            s1Done(c);
            config(c, undo);
            int flags0 = c.scenario().flags().size();
            long mark = LogTap.mark();
            WireCapture.describe = LeverBest1112Cases::describe;
            WireCapture.start();
            c.onClient(mc -> {
                Mod.set(CFG, "setEnabled", true);
                return null;
            });
            c.waitUntil("Lever Aura flips S2's lever", mc -> mc.level.getBlockState(p).getBlock() instanceof LeverBlock
                    && mc.level.getBlockState(p).getValue(LeverBlock.POWERED), 200);
            c.ctx().waitTicks(8);
            WireCapture.stop();
            List<String> sent = LogTap.since(mark).stream().filter(l -> l.contains("[LeverAura] flick sent")).toList();
            c.check(sent.size() == 1 && !sent.get(0).contains("(early)"), "want one non-early flick line, got " + sent);
            c.check(uses(p) == 1, uses(p) + " use_item_on on the wire, want 1");
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged: " + c.scenario().flags().subList(flags0, c.scenario().flags().size()));
        } finally {
            finishCase(c, undo, p);
        }
    }

    private static void finishCase(Session c, List<AutoCloseable> undo, BlockPos p) throws Exception {
        WireCapture.describe = null;
        WireCapture.stop();
        c.onClient(mc -> {
            BossAuraTurnCases.restore(undo);
            return null;
        });
        unbuild(c, p);
        c.hx().give(4, "minecraft:air");
        c.hx().sidebarClear();
        c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        // A case that failed early leaves at once: let this teleport home land before the next case's arrival (s2-open drew a Simulation flag 1 s after storm's failed exit).
        c.ctx().waitTicks(20);
    }

    private static void all(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            for (BlockPos p : LEVERS) {
                build(c, p);
            }
            c.hx().give(4, "minecraft:stick");
            standBy(c, LEVERS[0]);
            f7(c);
            s1Done(c);
            config(c, undo);
            int flags0 = c.scenario().flags().size();
            long mark = LogTap.mark();
            WireCapture.describe = LeverBest1112Cases::describe;
            WireCapture.start();
            int[] section = {0};
            for (BlockPos p : LEVERS) {
                standBy(c, p);
                c.onClient(mc -> {
                    Mod.set(CFG, "setEnabled", true);
                    return null;
                });
                c.waitUntil("Lever Aura flips " + p.toShortString(), mc -> mc.level.getBlockState(p).getBlock() instanceof LeverBlock
                        && mc.level.getBlockState(p).getValue(LeverBlock.POWERED), 200);
                c.ctx().waitTicks(8);
                c.onClient(mc -> {
                    Mod.set(CFG, "setEnabled", false);
                    return null;
                });
                section[0] = c.onClient(mc -> ((Number) Mod.staticCall("leveraura.P3SectionTracker", "section")).intValue());
            }
            WireCapture.stop();
            List<String> wire = WireCapture.snapshot().stream().map(WireCapture.Sent::text).toList();
            c.note("tracker section at the end: " + section[0] + " (S1's completion lines were sent, as Hypixel sends them before S2)");
            for (BlockPos p : LEVERS) {
                long uses = wire.stream().filter(w -> w.startsWith("use_item_on " + p.toShortString())).count();
                c.check(powered(c, p), "lever " + p.toShortString() + " was not flipped by Lever Aura");
                c.check(uses == 1, "lever " + p.toShortString() + ": " + uses + " use_item_on on the wire, want exactly 1");
            }
            List<String> sent = LogTap.since(mark).stream().filter(l -> l.contains("[LeverAura] flick sent")).toList();
            c.check(sent.size() == LEVERS.length, "want " + LEVERS.length + " flick sent lines, got " + sent.size());
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged Lever Aura: "
                    + c.scenario().flags().subList(flags0, c.scenario().flags().size()));
        } finally {
            WireCapture.describe = null;
            WireCapture.stop();
            c.onClient(mc -> {
                BossAuraTurnCases.restore(undo);
                return null;
            });
            for (BlockPos p : LEVERS) {
                unbuild(c, p);
            }
            c.hx().give(4, "minecraft:air");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    private static void same(Session c, SameTick.Act act) throws Exception {
        BlockPos p = LEVERS[4];
        List<AutoCloseable> undo = new ArrayList<>();
        SameTick st = null;
        try {
            build(c, p);
            SameTickCases.sticks(c);
            standBy(c, p);
            f7(c);
            config(c, undo);
            if (act == SameTick.Act.ATTACK) {
                // A mob under his crosshair after the aura turns the body: he attacks it every other tick.
                c.server().command("summon zombie " + (p.getX() - 3.5) + " " + p.getY() + " " + (p.getZ() + 0.5)
                        + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"leverall\"]}");
            }
            int flags0 = c.scenario().flags().size();
            long mark = LogTap.mark();
            WireCapture.describe = LeverBest1112Cases::describe;
            WireCapture.start();
            st = SameTickCases.start(c, act, pk -> pk instanceof ServerboundUseItemOnPacket);
            c.onClient(mc -> {
                Mod.set(CFG, "setEnabled", true);
                return null;
            });
            c.waitUntil("Lever Aura flips " + p.toShortString(), mc -> mc.level.getBlockState(p).getBlock() instanceof LeverBlock
                    && mc.level.getBlockState(p).getValue(LeverBlock.POWERED), 300);
            c.ctx().waitTicks(8);
            WireCapture.stop();
            c.check(LogTap.since(mark).stream().anyMatch(l -> l.contains("[LeverAura] flick sent")), "no Lever Aura flick line (the feature did not act)");
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged Lever Aura with his " + act + ": "
                    + c.scenario().flags().subList(flags0, c.scenario().flags().size()));
            SameTickCases.judge(c, st, "Lever Aura S3 lever with his " + act);
            st = null;
        } finally {
            WireCapture.describe = null;
            WireCapture.stop();
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                BossAuraTurnCases.restore(undo);
                if (mc.player != null && dev.testkit.compat.McCompat.screen(mc) != null) dev.testkit.compat.McCompat.setScreen(mc, null);
                return null;
            });
            unbuild(c, p);
            c.server().command("clear @a stick");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }
}
