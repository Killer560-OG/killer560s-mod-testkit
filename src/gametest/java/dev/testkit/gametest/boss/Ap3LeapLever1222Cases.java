package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;
import dev.testkit.gametest.Fixtures;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1222-ap3-leaplever-* (cheat jar): an AP3 Leap node never takes the tick of a section lever click that is waiting to go out.
 * <p>
 * He stands in reach of the high S2 lever (23,132,138) and left-clicks into the air every tick (SameTick ATTACK): ActionGate
 * holds the lever's aura at each tick's START for his queued click, and the click is gone again by END, where AP3 ticks. The
 * lever gets its "Not Activated" stand under that hold, then a Leap node is armed on his spot and his clicks stop three ticks
 * later. The old code leapt in the node's first tick with the lever still waiting.
 * <p>
 * Judged on the wire: the lever's use_item_on leaves in an earlier client tick than the use of the leap item, the node logged
 * that it stood back, and the leap still ran to its menu click. GrimAC silent (Session.test) with his attack in the ticks
 * around the lever click and the leap. -secret is Secret Aura's boss lever with No Rotate (the config AP3 routes assume),
 * -leveraura the same lever through Lever Aura, -rotate Secret Aura in its default turning mode.
 */
final class Ap3LeapLever1222Cases {

    private static final String EXEC = "ap3.Ap3Executor";
    private static final String LA = "leveraura.LeverAuraConfig";
    private static final String CU = "cheatutils.CheatUtilsConfig";
    private static final String FLC = "fastleap.FastLeapConfig";
    private static final String LM = "fastleap.LeapManager";
    private static final String MATE = "SicoKalebLever";
    private static final double X = 25.5, Y = 132, Z = 141.5;
    private static final float YAW = 90f;
    private static final int LX = 23, LY = 132, LZ = 138;
    private static final String LEVER = "useon " + LX + " " + LY + " " + LZ;

    private Ap3LeapLever1222Cases() {
    }

    static void register(Session s) {
        s.test("1222-ap3-leaplever-secret", c -> run(c, false, true));
        s.test("1222-ap3-leaplever-leveraura", c -> run(c, true, true));
        s.test("1222-ap3-leaplever-rotate", c -> run(c, false, false));
    }

    private static String describe(Object p) {
        if (p instanceof ServerboundUseItemOnPacket u) {
            BlockPos b = u.getHitResult().getBlockPos();
            return "useon " + b.getX() + " " + b.getY() + " " + b.getZ();
        }
        if (p instanceof ServerboundUseItemPacket) {
            return "useitem";
        }
        if (p instanceof ServerboundContainerClickPacket) {
            return "menuclick";
        }
        if (p instanceof ServerboundSwingPacket) {
            return "swing";
        }
        if (p instanceof ServerboundSetCarriedItemPacket) {
            return "carried";
        }
        return p instanceof ServerboundClientTickEndPacket ? "end" : "";
    }

    /** The captured play packets by client tick (a client_tick_end closes a tick), movement left out. */
    private static List<List<String>> ticks() {
        List<List<String>> out = new ArrayList<>();
        List<String> cur = new ArrayList<>();
        for (WireCapture.Sent w : WireCapture.snapshot()) {
            if (!w.phase().equals("play")) {
                continue;
            }
            String t = w.text();
            if (t.equals("end")) {
                out.add(cur);
                cur = new ArrayList<>();
            } else if (!t.isEmpty()) {
                cur.add(t);
            }
        }
        out.add(cur);
        return out;
    }

    private static int first(List<List<String>> wire, String packet) {
        for (int i = 0; i < wire.size(); i++) {
            if (wire.get(i).contains(packet)) {
                return i;
            }
        }
        return -1;
    }

    private static Object leapNode() {
        try {
            Class<?> cls = Mod.cls("com.killer560.hub.ap3.Ap3Node");
            Object n = cls.getConstructor(Mod.cls("com.killer560.hub.ap3.Ap3Node$Type"), double.class, double.class, double.class,
                    float.class, float.class).newInstance(Mod.enumValue("com.killer560.hub.ap3.Ap3Node$Type", "LEAP"), X, Y, Z, YAW, 0f);
            cls.getField("length").set(n, 2.0);
            cls.getField("width").set(n, 2.0);
            cls.getField("leapMode").set(n, Mod.enumValue("com.killer560.hub.ap3.Ap3Node$LeapMode", "IGN"));
            cls.getField("leapIgn").set(n, MATE);
            return n;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot make an AP3 LEAP node", e);
        }
    }

    private static void run(Session c, boolean leverAura, boolean noRotate) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("AP3 is cheat-only");
            return;
        }
        List<AutoCloseable> undo = new ArrayList<>();
        SameTick[] st = {null};
        try {
            if (noRotate) {
                // The owner's flagging exception: RotationPlace and Hitboxes are accepted with No Rotate, any other flag fails.
                dev.testkit.gametest.Scenario.acceptedFlag = l -> l.contains("RotationPlace") || l.contains("Hitboxes");
            }
            LightsDeviceCases.baseline(c, undo);
            c.server().command("forceload add 10 130 46 146");
            c.server().sync(20);
            c.server().command("fill 10 131 132 46 131 146 minecraft:stone");
            c.server().command("fill 10 132 132 46 138 146 minecraft:air");
            c.server().command("kill @e[tag=leaplever1222]");
            // No stand yet: neither aura takes a lever without its "Not Activated" stand.
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:lever[face=floor,facing=west,powered=false]",
                    LX, LY, LZ));
            c.server().sync(20);
            TerminalAuraCases.tp(c, X, Y, Z, YAW);
            c.ctx().waitTicks(10);
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            undo.add(c.onClient(mc -> Mod.with(CU, "AuraBossLevers", true)));
            undo.add(c.onClient(mc -> Mod.with(CU, "AuraNoRotate", noRotate)));
            undo.add(c.onClient(mc -> Mod.with(CU, "SecretAuraEnabled", !leverAura)));
            undo.add(c.onClient(mc -> Mod.with(CU, "AuraRange", 4.5)));
            undo.add(c.onClient(mc -> Mod.with(CU, "AuraCooldownMs", 100)));
            undo.add(c.onClient(mc -> Mod.with(LA, "SectionLevers", leverAura)));
            undo.add(c.onClient(mc -> Mod.with(LA, "SectionLeversEarly", leverAura)));
            undo.add(c.onClient(mc -> Mod.with(LA, "Range", 4.5)));
            undo.add(c.onClient(mc -> Mod.with(LA, "CooldownMs", 50)));
            undo.add(c.onClient(mc -> Mod.with("ap3.Ap3Config", "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with(FLC, "Enabled", true)));
            // The leap in slot 0, an empty hand held: the node swaps to it, uses it and clicks MATE's head in the menu.
            c.hx().give(0, Fixtures.byId("items.spirit-leap").payload().getAsJsonObject().get("stack").getAsString());
            JsonObject spec = Fixtures.byId("menus.spirit-leap").payload().getAsJsonObject().deepCopy();
            spec.getAsJsonObject("slots").getAsJsonObject("13").addProperty("name", "§a" + MATE);
            c.hx().call("menu.onUse", "id", "SPIRIT_LEAP", "menu", spec);
            c.onClient(mc -> {
                Mod.staticCall("ap3.Ap3Feature", "setForceDungeon", true);
                Mod.staticCall(EXEC, "stop", "test lane");
                Ap3TermAuraCases.setChain();
                mc.player.getInventory().setSelectedSlot(4);
                Mod.staticCall(LM, "setCooldownTicksForTest", 0.0);
                return null;
            });
            c.waitUntil("the leap in slot 0", mc -> "SPIRIT_LEAP".equals(
                    Mod.staticCall("cheatutils.CheatUtils", "skyblockId", mc.player.getInventory().getItem(0))), 60);
            LightsDeviceCases.newRun(c);
            LightsDeviceCases.openS2(c);
            c.ctx().waitTicks(20);

            // His left click into the air in every tick from here: each one is queued at END and still queued at the next START.
            st[0] = c.onClient(mc -> SameTick.start(SameTick.Act.ATTACK, 1, p -> p instanceof ServerboundUseItemOnPacket, 4, 4)
                    .digAnywhereWhen(() -> true));
            c.ctx().waitTicks(5);
            long mark = LogTap.mark();
            WireCapture.describe = Ap3LeapLever1222Cases::describe;
            WireCapture.start();
            c.server().command(String.format(Locale.ROOT, "summon minecraft:armor_stand %.1f %d %.1f {NoGravity:1b,Invisible:1b,"
                    + "CustomNameVisible:1b,CustomName:\"Not Activated\",Tags:[\"leaplever1222\"]}", LX + 0.5, LY + 1, LZ + 0.5));
            c.ctx().waitTicks(25);
            String refused = "ActionGate refused " + (leverAura ? "LEVER_AURA" : "SECRET_AURA");
            boolean waiting = LogTap.since(mark).stream().anyMatch(l -> l.contains(refused));
            List<List<String>> before = ticks();
            int early = first(before, LEVER);
            Object leap = leapNode();
            SameTick his = st[0];
            c.onClient(mc -> {
                Ap3TermAuraCases.setChain(leap);
                his.allow(3);
                return null;
            });
            int seenClick = -1;
            for (int t = 0; t < 160; t++) {
                c.ctx().waitTick();
                if (seenClick < 0 && first(ticks(), "menuclick") >= 0) {
                    seenClick = t;
                }
                if (seenClick >= 0 && t - seenClick >= 8) {
                    break;
                }
            }
            WireCapture.stop();
            List<String> lines = LogTap.since(mark);
            List<List<String>> wire = ticks();
            int leverTick = first(wire, LEVER);
            int leapTick = first(wire, "useitem");
            int clickTick = first(wire, "menuclick");
            long stoodBack = lines.stream().filter(l -> l.contains("a section lever click is waiting")).count();
            c.note(String.format(Locale.ROOT, "lever aura %b, No Rotate %b: armed at client tick %d; lever click tick %d, leap use tick %d,"
                            + " menu click tick %d; the aura was refused by the gate under his clicks: %b; 'lever click is waiting' lines: %d;"
                            + " his clicks: %s; wire from the arming on: %s", leverAura, noRotate, before.size() - 1, leverTick, leapTick,
                    clickTick, waiting, stoodBack, his.report(), wire.subList(Math.max(0, before.size() - 2), wire.size()).stream()
                            .map(t -> t.stream().filter(p -> !p.equals("swing")).toList()).toList()));
            c.note("AP3 and aura lines: " + lines.stream().filter(l -> l.contains("[AP3] leap #") || l.contains("click sent")
                    || l.contains("flick sent") || l.contains("click held") || l.contains("flick held")).limit(12).toList());
            c.check(his.done() > 10, "his clicks never went in (" + his.done() + "): nothing held the lever's aura");
            c.check(waiting, "the lever's aura never asked the gate under his clicks (no '" + refused + "' line): no lever click was waiting");
            c.check(early < 0, "the lever was clicked at tick " + early + " under his clicks, before the Leap node was armed: nothing tested");
            c.check(leapTick >= 0, "the leap never began: no use of the leap item went out");
            c.check(leverTick >= 0 && leverTick < leapTick, "the leap's use went out in client tick " + leapTick
                    + " and the waiting lever click in tick " + leverTick + " (-1 = never): the Leap node took the lever's tick");
            c.check(stoodBack >= 1, "the Leap node never logged that it stood back for the lever: the order was not its doing");
            c.check(clickTick > leapTick, "the leap did not run to its menu click (use tick " + leapTick + ", click tick " + clickTick + ")");
        } finally {
            SameTick his = st[0];
            c.onClient(mc -> {
                if (his != null) {
                    his.close();
                }
                try {
                    Mod.staticCall(EXEC, "stop", "test end");
                    Ap3TermAuraCases.setChain();
                    Mod.staticCall("ap3.Ap3Feature", "setForceDungeon", false);
                    if (mc.player.containerMenu != mc.player.inventoryMenu) {
                        mc.player.closeContainer();
                    }
                    Mod.staticCall(LM, "setCooldownTicksForTest", 0.0);
                } catch (Throwable t) {
                    System.out.println("[leaplever1222] reset failed: " + t);
                }
                return null;
            });
            WireCapture.stop();
            WireCapture.describe = null;
            c.hx().call("menu.onUse", "id", "SPIRIT_LEAP", "menu", null);
            c.hx().call("give", "slot", 0, "stack", "minecraft:air");
            c.server().command("kill @e[tag=leaplever1222]");
            c.server().command("fill 10 131 132 46 138 146 minecraft:air");
            c.server().command("forceload remove 10 130 46 146");
            LightsDeviceCases.cleanup(c, undo);
        }
    }
}
