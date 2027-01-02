package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * auraclose-1203: a chest click of an aura, a route or Auto Secret (util/ChestWindows.armAutomation) while an automation
 * runs: with Auto Close Chest OFF the window it opens is closed the tick vanilla could close it, and a window he opens
 * himself never is. The click is {@code AutoPuzzleUtil.chestClickForTest} on a real chest on the Grim server (default and
 * experimental), the close is the mod's own START tick; his action lands in the close's tick: 1203-same-auraclose-use /
 * -swap / -attack / -tp / -openclick / -twice, and 1203-auraclose-his-window / -his-same / -his-after1 / -after3 / -after5 /
 * -his-locked. Cheat jar only.
 */
final class HxAuraClose1203Cases {

    /** The class holding the test hook {@code chestClickForTest}. */
    private static final String AURA = "autopuzzles.AutoPuzzleUtil";
    private static final String puzzle = AURA;
    private static final String CLOSE_CONFIG = "com.killer560.hub.autoclosechest.AutoCloseChestConfig";
    private static volatile boolean driving;
    private static volatile boolean again;
    private static volatile boolean tpAct;
    /** TP rows: asks the server for a teleport from the click's own tick, so its accept meets the close a tick later. */
    private static volatile Runnable tpNow;
    /** Auto Secret reads as running: set after its own tick each tick, which ends a run that has no room. */
    private static volatile boolean secretRuns;
    private static final String SECRET = "autosecret.AutoSecretFeature";
    private static volatile int hisDelay = -1;
    /** The mod's secret click is retried every tick until it goes out (the first try may only turn the body, as in the real flow). */
    private static volatile boolean pendingClick;
    private static volatile int hisAfter = -1;
    /** His-same staging: 0 aim at his chest, 1 his right click queued (END of the tick before the mod's turn), 2 queued. */
    private static volatile int sameStep;
    private static volatile BlockPos hisPos;
    private static java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prevTap;
    private static volatile int tickNo;
    /** The mod's own click went out (the arming for his action) and how many closes the mod's own OwnClick sent. */
    private static volatile boolean clickSent;
    
    private static volatile int clickTick;
    /** The second click of -twice, retried each tick until the mod sends it. */
    private static volatile boolean secondPending;
    private static boolean hooked;
    private static volatile BlockPos chestPos;
    /** Client tick and packet of the close, block clicks and his attack, for the case note (why a tick did not share). */
    private static final java.util.List<String> TRACE = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private static final java.util.List<int[]> WIRE = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

    private HxAuraClose1203Cases() {
    }

    static void register(Session s) {
        s.test("1203-same-auraclose-use", c -> same(c, AURA, SameTick.Act.USE, false));
        s.test("1203-same-auraclose-swap", c -> same(c, AURA, SameTick.Act.SWAP, false));
        s.test("1203-same-auraclose-attack", c -> same(c, AURA, SameTick.Act.ATTACK, false));
        s.test("1203-same-auraclose-tp", c -> same(c, AURA, SameTick.Act.TP, false));
        s.test("1203-same-auraclose-openclick", c -> same(c, AURA, SameTick.Act.OPEN_CLICK, false));
        s.test("1203-same-auraclose-twice", c -> same(c, AURA, null, true));
        s.test("1203-auraclose-his-window", c -> hisWindow(c, AURA));
        s.test("1203-auraclose-his-same", c -> hisChest(c, AURA, 0, false));
        s.test("1203-auraclose-his-after1", c -> hisChest(c, AURA, 1, false));
        s.test("1203-auraclose-his-after3", c -> hisChest(c, AURA, 3, false));
        s.test("1203-auraclose-his-after5", c -> hisChest(c, AURA, 5, false));
        s.test("1203-auraclose-his-locked", c -> hisChest(c, AURA, 2, true));
        s.test("1203-auraclose-aura-warps", c -> auraWarps(c, true));
        s.test("1203-auraclose-aura-idle", c -> auraWarps(c, false));
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (secretRuns && mc.player != null) {
                Mod.setField(SECRET, "phase", Mod.enumValue(SECRET + "$Phase", "WAITING"));
            }
            if (driving && hisAfter == 0 && mc.player != null && mc.gameMode != null) {
                // His right click as a player makes it: look on his chest (sent in this tick's flying), then the press queued
                // before the next START, where the mod's own click must see it and wait a tick (two block clicks in one tick
                // are GrimAC MultiPlace).
                if (sameStep == 0) {
                    hisAim(mc);
                    sameStep = 1;
                } else if (sameStep == 1) {
                    net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                    sameStep = 2;
                }
            }
        });
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            tickNo++;
            if (driving && mc.player != null) {
                if (pendingClick && (hisAfter != 0 || sameStep == 2) && Boolean.TRUE.equals(Mod.staticCall(puzzle, "chestClickForTest", chestPos))) {
                    pendingClick = false;
                    clickSent = true;
                    Runnable tp = tpNow;
                    if (tp != null) {
                        tp.run();
                    }
                    clickTick = tickNo;
                    if (hisAfter > 0) {
                        hisDelay = hisAfter;
                    }
                }
                boolean open = windowOpen(mc);
                if (hisDelay == 1) {
                    hisAim(mc); // the look goes out in this tick's flying; his click follows a tick later, as a player's flick and click do
                }
                if (hisDelay == 0) {
                    hisClick(mc);
                }
                if (hisDelay > 0) {
                    hisDelay--;
                }
                if (again && closes() > 0) {
                    again = false; // the second chest click is tried from the tick the mod's close went out
                    secondPending = true;
                }
                if (secondPending && Boolean.TRUE.equals(Mod.staticCall(puzzle, "chestClickForTest", chestPos))) {
                    secondPending = false; // ActionGate holds it past the close's tick; it goes out once the screen settles
                }
            }
        });
    }

    /** His own right click on his own chest, as the player makes it. */
    private static void hisClick(net.minecraft.client.Minecraft mc) {
        hisDelay = -1;
        Vec3 aim = new Vec3(hisPos.getX() + 0.5, hisPos.getY() + 0.875, hisPos.getZ() + 0.5);
        mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(aim, net.minecraft.core.Direction.UP, hisPos, false));
    }

    /** His look turned onto his chest. */
    private static void hisAim(net.minecraft.client.Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 aim = new Vec3(hisPos.getX() + 0.5, hisPos.getY() + 0.875, hisPos.getZ() + 0.5);
        double dx = aim.x - eye.x;
        double dz = aim.z - eye.z;
        mc.player.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        mc.player.setXRot((float) -Math.toDegrees(Math.atan2(aim.y - eye.y, Math.sqrt(dx * dx + dz * dz))));
    }

    private static boolean windowOpen(net.minecraft.client.Minecraft mc) {
        return mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu;
    }

    private static void tap(Session c) {
        WIRE.clear();
        TRACE.clear();
        c.onClient(mc -> {
            java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prev = dev.testkit.harness.PacketTrace.tap;
            prevTap = prev;
            dev.testkit.harness.PacketTrace.tap = p -> {
                if (prev != null) {
                    prev.accept(p);
                }
                int kind = p instanceof ServerboundContainerClosePacket cp && cp.getContainerId() != 0 ? 1 : p instanceof ServerboundUseItemOnPacket ? 2 : 0;
                if (kind != 0) {
                    WIRE.add(new int[]{kind, tickNo});
                }
                String n = p.getClass().getSimpleName();
                if (kind != 0 || n.contains("Attack") || n.contains("Punch") || n.contains("Swing") || n.contains("Interact")) {
                    TRACE.add(tickNo + ":" + (kind == 1 ? "close" : kind == 2 ? "useOn" : n.replace("Serverbound", "").replace("Packet", "")));
                }
            };
            return null;
        });
    }

    private static int closes() {
        synchronized (WIRE) {
            return (int) WIRE.stream().filter(a -> a[0] == 1).count();
        }
    }

    private static boolean sameWireTick() {
        synchronized (WIRE) {
            for (int[] a : WIRE) {
                if (a[0] == 1) {
                    for (int[] b : WIRE) {
                        if (b[0] == 2 && b[1] == a[1]) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static void setup(Session c, boolean sticks) {
        HxStray1125Cases.area(c);
        HxStray1125Cases.standAt(c, HxStray1125Cases.XA, HxStray1125Cases.Y, HxStray1125Cases.ZA);
        if (sticks) {
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
        }
        c.onClient(mc -> {
            ModUnderTest.set(ModUnderTest.config(CLOSE_CONFIG), "setEnabled", false); // the window must open
            return null;
        });
        c.ctx().getInput().releaseKey(o -> o.keyShift); // a sneaking click with an item in hand never opens a chest
        chestPos = HxStray1125Cases.floor(HxStray1125Cases.XA + 2, HxStray1125Cases.ZA - 1).above();
        c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=south]",
                chestPos.getX(), chestPos.getY(), chestPos.getZ()));
        c.waitUntil("the chest on the client", mc -> mc.level.getBlockState(chestPos)
                .getBlock() instanceof net.minecraft.world.level.block.ChestBlock, 100);
    }

    /** The mod's secret click on the chest, then up to 60 ticks of its close; true when the window opened and shut again. */
    private static boolean clickAndClose(Session c, boolean[] opened) {
        pendingClick = true;
        driving = true;
        for (int t = 0; t < 60; t++) {
            if (tpAct && (opened[0] || clickSent)) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~"); // a teleport accept in the close's ticks
            }
            c.ctx().waitTick();
            boolean open = c.onClient(HxAuraClose1203Cases::windowOpen);
            opened[0] |= open;
            if (opened[0] && !open && !again) {
                break;
            }
        }
        c.ctx().waitTicks(3);
        return opened[0] && !c.onClient(HxAuraClose1203Cases::windowOpen);
    }

    /** The etherwarp the window used to block: sent through the map's executor from the spot, it must land on its block. */
    private static void warpLands(Session c) {
        driving = false;
        int warps0 = HxStray1125Cases.warps(c);
        BlockPos block = HxStray1125Cases.floor(HxStray1125Cases.XA + 8, HxStray1125Cases.ZA);
        c.hx().give(2, "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,tuned_transmission:4},unbreakable={}]");
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(2);
            return null;
        });
        c.ctx().getInput().holdKey(o -> o.keyShift);
        c.ctx().waitTicks(3);
        c.onClient(mc -> {
            HxStray1125Cases.run(mc, HxStray1125Cases.nodes(mc.player.position(), block));
            return null;
        });
        for (int i = 0; i < 80 && HxStray1125Cases.warps(c) == warps0; i++) {
            c.ctx().waitTick();
        }
        c.ctx().waitTicks(10);
        Vec3 end = c.onClient(mc -> mc.player.position());
        int sent = HxStray1125Cases.warps(c) - warps0;
        c.note(String.format(Locale.ROOT, "etherwarp after the chest: %d server warp(s), ended %.2f,%.2f", sent, end.x, end.z));
        c.check(sent >= 1, "no etherwarp reached the server after the secret chest (the sneak was never heard)");
        c.check(Math.abs(end.x - (block.getX() + 0.5)) < 0.1 && Math.abs(end.z - (block.getZ() + 0.5)) < 0.1,
                "the etherwarp after the secret chest did not land on its block");
    }

    private static final String CHEAT_CFG = "com.killer560.hub.cheatutils.CheatUtilsConfig";

    /**
     * The real flow, no hook: Secret Aura clicks a chest in reach while Auto Secret runs ({@code running}), with
     * Auto Close Chest OFF. The window must be closed at once and every hop must land (before auraclose-1203 the open window
     * released the sneak and the hops after it waited for good). With nothing running ({@code !running}) plain Secret Aura keeps
     * today's behavior: the window stays open until the player closes it.
     */
    private static void auraWarps(Session c, boolean running) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Secret Aura and the map's hops are cheat-only");
            return;
        }
        hook();
        HxKit.Settings dungeon = null;
        try {
            dungeon = HxTriggerDelayCases.dungeon(c); // Secret Aura clicks only in a dungeon, on a Hypixel address
            setup(c, false);
            int windows0 = c.onClient(mc -> (Integer) Mod.staticCall("util.ChestWindows", "count"));
            c.onClient(mc -> {
                secretRuns = running;
                Object cfg = ModUnderTest.config(CHEAT_CFG);
                ModUnderTest.set(cfg, "setAuraChests", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                ModUnderTest.set(cfg, "setAuraRange", 4.5);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
                return null;
            });
            boolean opened = false;
            for (int t = 0; t < 120; t++) {
                c.ctx().waitTick();
                opened |= c.onClient(mc -> (Integer) Mod.staticCall("util.ChestWindows", "count")) > windows0;
                if (opened && c.onClient(mc -> !windowOpen(mc))) {
                    break;
                }
            }
            c.ctx().waitTicks(10);
            boolean open = c.onClient(HxAuraClose1203Cases::windowOpen);
            c.note(String.format(Locale.ROOT, "running %b: chest window arrived %b, still open %b", running, opened, open));
            c.check(opened, "Secret Aura never clicked the chest (nothing tested)");
            if (running) {
                c.check(!open, "the chest window the aura opened is still open");
                c.onClient(mc -> {
                    ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled");
                    secretRuns = false;
                    Mod.setField(SECRET, "phase", Mod.enumValue(SECRET + "$Phase", "IDLE"));
                    return null;
                });
                warpLands(c); // the sneak the open window used to release is back: the next etherwarp lands
            } else {
                c.check(open, "plain Secret Aura (no automation running) closed its chest window: today's behavior changed");
            }
        } finally {
            c.onClient(mc -> {
                ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled");
                secretRuns = false;
                Mod.setField(SECRET, "phase", Mod.enumValue(SECRET + "$Phase", "IDLE"));
                if (mc.player != null && windowOpen(mc)) {
                    mc.player.closeContainer();
                }
                return null;
            });
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air",
                    chestPos.getX(), chestPos.getY(), chestPos.getZ()));
            HxStray1125Cases.cleanup(c);
            if (dungeon != null) {
                dungeon.close();
            }
        }
    }

    private static void same(Session c, String cls, SameTick.Act act, boolean twice) {
                if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the test hook runs the cheat build's automations only");
            return;
        }
        hook();
        SameTick st = null;
        tpAct = act == SameTick.Act.TP;
        tpNow = tpAct ? () -> c.server().command("execute as @a at @s run tp @s ~ ~ ~") : null;
        try {
            setup(c, true);
            if (act == SameTick.Act.ATTACK) {
                // a big interaction entity around him, so his left click has a target whatever look he has
                c.server().command(String.format(Locale.ROOT, "summon minecraft:interaction %.2f %.2f %.2f "
                        + "{width:6f,height:6f,response:true,Tags:[\"sametick\"]}", HxStray1125Cases.XA, HxStray1125Cases.Y - 2,
                        HxStray1125Cases.ZA));
            }
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            c.ctx().waitTicks(3);
            tap(c);
            if (act != null) {
                st = c.onClient(mc -> {
                    SameTick t = SameTick.start(act, 1, p -> p instanceof ServerboundContainerClosePacket cc && cc.getContainerId() != 0, 4, 5);
                    // He can only open his inventory with no window up: E over the chest's window closes it instead, and
                    // swapping its screen out unclosed would leave the mod nothing on screen to close.
                    if (act == SameTick.Act.OPEN_CLICK) {
                        return t.noScreen();
                    }
                    return act == SameTick.Act.ATTACK ? t.armedBy(() -> clickSent) : t; // the mod yields to his attack: it starts after the click
                });
            }
            for (int trial = 0; trial < (act == SameTick.Act.ATTACK || twice ? 1 : 3); trial++) {
                clickSent = false;
                boolean[] opened = {false};
                again = twice;
                boolean closed = clickAndClose(c, opened);
                // a teleport that reaches the server ahead of the click makes it drop the click: click again
                for (int redo = 0; tpAct && !opened[0] && redo < 3; redo++) {
                    c.ctx().waitTicks(20);
                    clickSent = false;
                    closed = clickAndClose(c, opened);
                }
                again = false;
                c.check(opened[0], "trial " + trial + ": the chest window never opened (nothing tested)");
                c.check(closed, "trial " + trial + ": the secret chest's window is still open");
                c.ctx().waitTicks(20); // the lid shuts before the next click
            }
            if (twice) {
                for (int t = 0; t < 80 && (secondPending || c.onClient(HxAuraClose1203Cases::windowOpen)); t++) {
                    c.ctx().waitTick();
                }
                int uses;
                synchronized (WIRE) {
                    uses = (int) WIRE.stream().filter(a -> a[0] == 2).count();
                }
                c.check(!secondPending && uses >= 2, "the second chest click never went out (nothing tested): uses " + uses);
                c.note("second chest click in the close's own tick: " + sameWireTick() + " (the Grim result judges it)");
            }
            if (st != null) {
                synchronized (TRACE) {
                    c.note("wire by client tick: " + String.join(" ", TRACE.subList(0, Math.min(60, TRACE.size()))) + ", click sent at tick "
                            + clickTick + ", mod closes " + closes());
                }
                // His attack cannot share the close's tick: the chest screen opening drops a click queued before it, so his
                // attacks start the tick after the close. Both must reach the wire, the close first.
                SameTick.judge(c, st, "automation chest close",
                        act == SameTick.Act.ATTACK ? SameTick.Expect.MET : SameTick.Expect.SHARE);
                st.close();
                st = null;
            }
            if (act == SameTick.Act.TP) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
            }
            warpLands(c);
        } finally {
            driving = false;
            pendingClick = false;
            again = false;
            tpAct = false;
            tpNow = null;
            secondPending = false;
            clickSent = false;
            SameTick s2 = st;
            c.onClient(mc -> {
                if (s2 != null) {
                    s2.close(); // puts back the tap it wrapped, which is ours
                }
                dev.testkit.harness.PacketTrace.tap = prevTap;
                if (mc.player != null && windowOpen(mc)) {
                    mc.player.closeContainer();
                }
                return null;
            });
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air",
                    chestPos.getX(), chestPos.getY(), chestPos.getZ()));
            HxStray1125Cases.cleanup(c);
        }
    }

    /** A chest window he opens himself a second after the click (the chest's window already closed by the mod) stays open. */
    private static void hisWindow(Session c, String cls) {
                if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the test hook runs the cheat build's automations only");
            return;
        }
        hook();
        try {
            setup(c, false);
            c.onClient(mc -> {
                mc.player.setYRot(0f);
                return null;
            });
            boolean[] opened = {false};
            boolean closed = clickAndClose(c, opened);
            c.check(opened[0] && closed, "the secret chest's window did not open and close (nothing tested)");
            // his own chest, opened by his own use (as a player does) after the mark was spent
            c.onClient(mc -> {
                mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                        new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(chestPos), net.minecraft.core.Direction.UP,
                                chestPos, false));
                return null;
            });
            c.ctx().waitTicks(20);
            c.check(c.onClient(HxAuraClose1203Cases::windowOpen),
                    "the mod closed a chest window he opened himself");
        } finally {
            driving = false;
            pendingClick = false;
            c.onClient(mc -> {
                if (mc.player != null && windowOpen(mc)) {
                    mc.player.closeContainer();
                }
                return null;
            });
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air",
                    chestPos.getX(), chestPos.getY(), chestPos.getZ()));
            HxStray1125Cases.cleanup(c);
        }
    }

    /**
     * His own chest, opened {@code after} ticks after the mod's secret click (0: in the same tick), with 150 ms of latency so
     * both answers come after both clicks, or, {@code locked}, with the puzzle chest blocked (its window never comes). The
     * mod must send no close at all: a window is on screen 20 ticks later and the wire holds no close packet.
     */
    private static void hisChest(Session c, String cls, int after, boolean locked) {
                if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the test hook runs the cheat build's automations only");
            return;
        }
        hook();
        try {
            setup(c, false);
            hisPos = HxStray1125Cases.floor(HxStray1125Cases.XA + 2, HxStray1125Cases.ZA + 2).above();
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=north]",
                    hisPos.getX(), hisPos.getY(), hisPos.getZ()));
            if (locked) {
                c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:stone",
                        chestPos.getX(), chestPos.getY() + 1, chestPos.getZ()));
            }
            c.waitUntil("his chest on the client", mc -> mc.level.getBlockState(hisPos)
                    .getBlock() instanceof net.minecraft.world.level.block.ChestBlock, 100);
            tap(c);
            c.onClient(mc -> {
                dev.testkit.harness.Latency.install(150);
                hisAfter = after;
                sameStep = 0;
                clickSent = false;
                
                pendingClick = true;
                driving = true;
                return null;
            });
            c.ctx().waitTicks(40);
            boolean open = c.onClient(HxAuraClose1203Cases::windowOpen);
            int uses;
            synchronized (WIRE) {
                uses = (int) WIRE.stream().filter(a -> a[0] == 2).count();
            }
            c.note("after " + after + " tick(s), locked " + locked + ": window open " + open + ", mod closes " + closes()
                    + ", block clicks on the wire " + uses);
            c.check(clickSent && uses >= 2, "the mod's click and his both must go out (nothing tested): sent " + clickSent + ", uses " + uses);
            if (after == 0) {
                // His press was queued before the mod's turn: the mod waits a tick, so no tick carries two block clicks
                // (MultiPlace); his chest was clicked first, so a window is on screen and no close of the mod's went before it.
                synchronized (WIRE) {
                    for (int[] x : WIRE) {
                        for (int[] y : WIRE) {
                            c.check(x == y || x[0] != 2 || y[0] != 2 || x[1] != y[1], "two block clicks in client tick " + x[1]);
                        }
                    }
                }
                c.check(open, "no chest window is on screen: the mod closed the one he opened (or none ever opened)");
                return;
            }
            c.check(open, "no chest window is on screen: the mod closed the one he opened (or none ever opened)");
            // a close is the mod's own window shut before his click left (wire order); one after his click would be his window
            int closeAt = -1;
            int hisUseAt = -1;
            int usesSeen = 0;
            synchronized (WIRE) {
                for (int i = 0; i < WIRE.size(); i++) {
                    int kind = WIRE.get(i)[0];
                    if (kind == 1 && closeAt < 0) {
                        closeAt = i;
                    }
                    if (kind == 2 && ++usesSeen == 2) {
                        hisUseAt = i;
                    }
                }
            }
            c.note("wire order: close at " + closeAt + ", his click at " + hisUseAt);
            c.check(closes() <= 1 && (closeAt < 0 || closeAt < hisUseAt),
                    "the puzzle closed " + closes() + " window(s) after his click left (a chest of his in play)");
        } finally {
            driving = false;
            pendingClick = false;
            pendingClick = false;
            hisAfter = -1;
            sameStep = 0;
            hisDelay = -1;
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = prevTap;
                dev.testkit.harness.Latency.remove();
                if (mc.player != null && windowOpen(mc)) {
                    mc.player.closeContainer();
                }
                return null;
            });
            for (BlockPos b : new BlockPos[]{chestPos, chestPos.above(), hisPos}) {
                c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air", b.getX(), b.getY(), b.getZ()));
            }
            HxStray1125Cases.cleanup(c);
        }
    }
}
