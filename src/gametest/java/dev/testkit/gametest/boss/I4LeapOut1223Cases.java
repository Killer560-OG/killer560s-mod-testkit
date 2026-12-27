package dev.testkit.gametest.boss;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.Fixtures;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.minecraft.client.KeyMapping;
import net.minecraft.world.inventory.ContainerInput;

import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.boss.CrystalLeap1112Cases.FLC;
import static dev.testkit.gametest.boss.CrystalLeap1112Cases.LM;
import static dev.testkit.gametest.boss.CrystalLeap1112Cases.MATE;
import static dev.testkit.gametest.boss.CrystalLeap1112Cases.chatCount;
import static dev.testkit.gametest.boss.CrystalLeap1112Cases.cheat;
import static dev.testkit.gametest.boss.CrystalLeap1112Cases.cooldown;
import static dev.testkit.gametest.boss.CrystalLeap1112Cases.count;
import static dev.testkit.gametest.boss.CrystalLeap1112Cases.firstTick;
import static dev.testkit.gametest.boss.CrystalLeap1112Cases.line;
import static dev.testkit.gametest.boss.CrystalLeap1112Cases.self;
import static dev.testkit.gametest.boss.CrystalLeap1112Cases.ticks;

/**
 * I4 Leap Out (its own card, not Fast Leap's P3 row I4), with Fast Leap itself off. On the pre-4 pad of the F7 boss Auto
 * leaps on HIS OWN "completed a device!" line and Fast Leap on a left click, to the class, the player or the Melody
 * caller picked, else the backup. Two teammates' heads stand in the menu, so the slot clicked says which one was meant.
 * Every case that expects silence also makes the feature leap from the same setup. The 1223-same-i4out cases put his own
 * use, attack, hotbar swap, container click or a second line into the tick the line starts the leap and assert both on
 * the wire (the session's GrimAC check judges the rest; run on default and experimental Grim).
 */
final class I4LeapOut1223Cases {

    private static final String CFG = "fastleap.I4LeapConfig";
    private static final String I4 = "i4sensors.I4SensorsConfig";
    private static final String BACKUP = "SicoKalebBack";
    private static final String FOE = "SicoKalebFoe";
    private static final int MATE_SLOT = 13, BACKUP_SLOT = 11;
    private static final double X = 63.5, Y = 127, Z = 35.5;

    private interface Body {
        void run(String me) throws Exception;
    }

    private I4LeapOut1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-i4out-auto", I4LeapOut1223Cases::auto);
        s.test("1223-i4out-fast", I4LeapOut1223Cases::fast);
        s.test("1223-i4out-class", I4LeapOut1223Cases::clazz);
        s.test("1223-i4out-melody", I4LeapOut1223Cases::melody);
        s.test("1223-i4out-no-pick", I4LeapOut1223Cases::noPick);
        s.test("1223-i4out-prevent-inputs", I4LeapOut1223Cases::prevent);
        for (String act : new String[] {"use-key", "attack", "swap", "click", "second"}) {
            s.test("1223-same-i4out-" + act, c -> sameTick(c, act));
        }
    }

    // ---- the pad -------------------------------------------------------------------------------------------------

    private static String done(String name) {
        return name + " completed a device! (1/7) (5.66s | 5.66s)";
    }

    private static Object type(String name) {
        return Mod.enumValue(CFG + "$TargetType", name);
    }

    private static Object clazz(String name) {
        return Mod.enumValue("dungeonclass.DungeonClass", name);
    }

    private static void set(Session c, String setter, Object v) {
        c.ctx().runOnClient(mc -> Mod.set(CFG, setter, v));
    }

    /** The tab list with him, MATE as a {@code mate} ("Mage XL" or "DEAD") and BACKUP as a Tank, read by the mod. */
    private static void party(Session c, String me, String mate) {
        c.hx().tab(List.of("[120] " + me + " (Archer L)", "[110] " + MATE + " (" + mate + ")", "[100] " + BACKUP + " (Tank XX)"),
                null, null);
        boolean dead = mate.equals("DEAD");
        c.waitUntil("the mod to read " + MATE + " as " + mate, mc -> {
            Object t = Mod.staticCall("fastleap.Teammates", "byName", MATE);
            return t != null && Mod.staticCall("fastleap.Teammates", "byName", BACKUP) != null
                    && dead == (Boolean) Mod.call(t, "dead");
        }, 100);
    }

    private static JsonObject menu() {
        JsonObject spec = Fixtures.byId("menus.spirit-leap").payload().getAsJsonObject().deepCopy();
        spec.getAsJsonObject("slots").getAsJsonObject("" + MATE_SLOT).addProperty("name", "§a" + MATE);
        spec.getAsJsonObject("slots").getAsJsonObject("" + BACKUP_SLOT).addProperty("name", "§b[MVP§c+§b] " + BACKUP);
        return spec;
    }

    /** F7 boss, him on the pad with the leap in hand and a menu answering it, I4 Leap Out on with MATE as its player. */
    private static void pad(Session c, String mode, Body body) throws Exception {
        if (!cheat()) {
            c.skipLegit("legit jar: I4 Leap Out is cheat-only");
            return;
        }
        String me = self(c);
        try (HxKit.Settings on = new HxKit.Settings(c).with(FLC, "Enabled", false).with(CFG, "Enabled", true)
                .with(CFG, "Auto", mode.equals("AUTO")).with(CFG, "FastLeap", mode.equals("FAST"))
                .with(CFG, "PreventInputs", false).with(CFG, "TargetType", type("PLAYER")).with(CFG, "TargetName", MATE)
                .with(CFG, "BackupName", "")) {
            c.server().command("forceload add 60 32 74 51");
            c.server().sync(20);
            c.server().command("fill 60 126 32 74 126 39 minecraft:stone");
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            SimonSaysCases.arriveAt(c, X, Y, Z, 270f, 0f);
            c.waitUntil("Floor7Tracker.inF7Boss", mc -> Boolean.TRUE.equals(Mod.staticCall("fastleap.Floor7Tracker", "inF7Boss")), 100);
            c.ctx().runOnClient(mc -> Mod.staticCall("fastleap.I4LeapFeature", "onWorldChange"));
            party(c, me, "Mage XL");
            c.hx().give(0, Fixtures.byId("items.spirit-leap").payload().getAsJsonObject().get("stack").getAsString());
            c.hx().call("menu.onUse", "id", "SPIRIT_LEAP", "menu", menu());
            c.ctx().runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            c.waitUntil("the leap in slot 0", mc -> "SPIRIT_LEAP".equals(
                    Mod.staticCall("cheatutils.CheatUtils", "skyblockId", mc.player.getInventory().getItem(0))), 60);
            ready(c);
            body.run(me);
        } finally {
            WireCapture.stop();
            c.ctx().runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
                Mod.staticCall(LM, "setCooldownTicksForTest", 0.0);
                Mod.staticCall("fastleap.I4LeapFeature", "onWorldChange");
            });
            c.hx().call("menu.onUse", Hx.args("id", "SPIRIT_LEAP", "menu", JsonNull.INSTANCE));
            c.hx().call("give", "slot", 0, "stack", "minecraft:air");
            c.hx().tabClear();
            c.ctx().runOnClient(mc -> Mod.staticCall("fastleap.Teammates", "clear"));
            c.server().command("testkit remove " + FOE);
            // Home before the floor goes: a fall there reads as the next case's own flag.
            GrimTickCases.home(c);
            c.ctx().waitTicks(20);
            c.server().command("fill 60 124 32 74 132 51 minecraft:air");
            c.server().command("forceload remove 60 32 74 51");
        }
    }

    /** No cooldown, no leap under way, past ActionGate's settle after a teleport. */
    private static void ready(Session c) {
        c.waitUntil("no leap under way", mc -> !(Boolean) Mod.staticCall(LM, "isBusy") && McCompat.screen(mc) == null, 100);
        c.ctx().runOnClient(mc -> Mod.staticCall(LM, "setCooldownTicksForTest", 0.0));
        c.ctx().waitTicks(10);
    }

    private static void click(Session c) {
        c.ctx().getInput().pressMouse(McKeys.mouse(0));
    }

    /** {@code act} makes exactly one leap: one use, one click, on {@code slot}. */
    private static void leaps(Session c, int slot, String what, Runnable act) {
        ready(c);
        long since = c.hx().head();
        WireCapture.start();
        act.run();
        c.waitUntil(what + " leaped (cooldown starts)", mc -> cooldown(c) > 0, 80);
        c.ctx().waitTicks(8);
        WireCapture.stop();
        List<JsonObject> clicks = c.hx().events(since, "container.click");
        c.note(what + ": " + clicks);
        c.check(count("UseItem") == 1 && count("ContainerClick") == 1, what + ": " + count("UseItem") + " uses and "
                + count("ContainerClick") + " menu clicks, want 1 and 1: " + ticks());
        c.check(clicks.size() == 1 && clicks.get(0).get("slot").getAsInt() == slot,
                what + " clicked " + clicks + ", want slot " + slot);
    }

    /** {@code act} sends no leap packet for 30 ticks. */
    private static void stays(Session c, String what, Runnable act) {
        ready(c);
        WireCapture.start();
        act.run();
        c.ctx().waitTicks(30);
        WireCapture.stop();
        c.check(count("UseItem") == 0 && count("ContainerClick") == 0 && cooldown(c) == 0, what + " leaped: " + ticks());
    }

    // ---- which target, and when ----------------------------------------------------------------------------------

    private static void auto(Session c) throws Exception {
        pad(c, "AUTO", me -> {
            stays(c, "a teammate's device line", () -> line(c, done(MATE)));
            leaps(c, MATE_SLOT, "his own device line", () -> line(c, done(me)));
            stays(c, "a left click with Fast Leap off", () -> click(c));
            // Off the pad his line is some other device.
            SimonSaysCases.arriveAt(c, X + 7, Y, Z, 270f, 0f);
            stays(c, "his own line away from the pad", () -> line(c, done(me)));
            SimonSaysCases.arriveAt(c, X, Y, Z, 270f, 0f);
            leaps(c, MATE_SLOT, "his own line back on the pad", () -> line(c, done(me)));
            set(c, "setAuto", false);
            stays(c, "his own line with Auto off", () -> line(c, done(me)));
        });
    }

    private static void fast(Session c) throws Exception {
        pad(c, "FAST", me -> {
            stays(c, "his own device line with Auto off", () -> line(c, done(me)));
            leaps(c, MATE_SLOT, "a left click on the pad", () -> click(c));
            c.check(count("PunchPacket") == 0, "the click also hit the world: " + ticks());
            c.ctx().waitTicks(6); // past the click delay
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(1);
                return null;
            });
            stays(c, "a left click with no leap in hand", () -> click(c));
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                return null;
            });
            set(c, "setFastLeap", false);
            stays(c, "a left click with Fast Leap off", () -> click(c));
        });
    }

    private static void clazz(Session c) throws Exception {
        pad(c, "AUTO", me -> {
            set(c, "setTargetType", type("CLASS"));
            Object was = c.onClient(mc -> Mod.get(CFG, "getTargetClass"));
            try {
                set(c, "setTargetClass", clazz("MAGE"));
                leaps(c, MATE_SLOT, "the Mage", () -> line(c, done(me)));
                set(c, "setTargetClass", clazz("TANK"));
                leaps(c, BACKUP_SLOT, "the Tank", () -> line(c, done(me)));
                set(c, "setTargetClass", clazz("HEALER"));
                refused(c, "a class nobody plays", "Failed to leap! Healer not found", me);
                party(c, me, "DEAD");
                set(c, "setTargetClass", clazz("MAGE"));
                refused(c, "a dead Mage", "Failed to leap! Mage not found", me);
            } finally {
                set(c, "setTargetClass", was);
            }
        });
    }

    /** His own line sends nothing and says {@code text} once. */
    private static void refused(Session c, String what, String text, String me) {
        int before = chatCount(c, text);
        stays(c, what, () -> line(c, done(me)));
        int said = chatCount(c, text) - before;
        c.check(said == 1, what + ": \"" + text + "\" said " + said + " times, want once");
    }

    private static void melody(Session c) throws Exception {
        pad(c, "AUTO", me -> {
            set(c, "setTargetType", type("MELODY"));
            set(c, "setBackupType", Mod.enumValue(CFG + "$BackupType", "PLAYER"));
            set(c, "setBackupName", BACKUP);
            try {
                line(c, "Party > [MVP+] " + me + ": Melody 1/3");
                line(c, "Party > " + MATE + ": gg that was 9/10");
                leaps(c, BACKUP_SLOT, "no Melody caller yet, so the backup", () -> line(c, done(me)));
                line(c, "Party > [VIP] " + MATE + ": Melody 1/3");
                leaps(c, MATE_SLOT, "the Melody caller", () -> line(c, done(me)));
                line(c, "Party > [MVP+] " + BACKUP + ": Melody terminal: 66%");
                leaps(c, BACKUP_SLOT, "the newer Melody caller", () -> line(c, done(me)));
                line(c, "Party > " + MATE + ": 2/3");
                party(c, me, "DEAD");
                leaps(c, BACKUP_SLOT, "a dead Melody caller, so the backup", () -> line(c, done(me)));
            } finally {
                set(c, "setBackupType", Mod.enumValue(CFG + "$BackupType", "CLASS"));
            }
        });
    }

    private static void noPick(Session c) throws Exception {
        pad(c, "AUTO", me -> {
            c.check(c.onClient(mc -> Mod.get(CFG, "getTargetClass") == null && Mod.get(CFG, "getBackupClass") == null),
                    "premise: no class is picked by default");
            set(c, "setTargetName", "");
            refused(c, "no player picked", "No target player set", me);
            set(c, "setTargetType", type("CLASS"));
            refused(c, "no class picked", "No target class set", me);
            set(c, "setTargetType", type("MELODY"));
            refused(c, "no Melody caller and no backup", "No melody player known and no backup set", me);
            line(c, "Party > " + MATE + ": 1/4");
            leaps(c, MATE_SLOT, "a Melody caller", () -> line(c, done(me)));
        });
    }

    /** Prevent Inputs: with Auto i4 on and the device lit, W and the mouse do nothing until his line; the leap still goes. */
    private static void prevent(Session c) throws Exception {
        pad(c, "AUTO", me -> {
            try (HxKit.Settings auto = new HxKit.Settings(c).with(I4, "AutoI4Enabled", true)) {
                c.check(walked(c) > 0.3 && turned(c) > 1, "premise: W walks and the mouse turns him on the pad");
                SimonSaysCases.arriveAt(c, X, Y, Z, 270f, 0f);
                set(c, "setPreventInputs", true);
                c.check(walked(c) > 0.3, "W was blocked before the device started");
                SimonSaysCases.arriveAt(c, X, Y, Z, 270f, 0f);
                c.server().command("setblock 66 128 50 minecraft:emerald_block");
                c.waitUntil("the device running", mc -> (Boolean) Mod.field("fastleap.I4LeapFeature", "deviceStarted"), 60);
                c.check((Boolean) c.onClient(mc -> Mod.staticCall("fastleap.I4LeapFeature", "blocksInput")), "inputs not held on a lit device");
                double held = walked(c);
                c.check(held < 0.01, "W still walked " + held + " blocks while the device ran");
                double turned = turned(c);
                c.check(turned < 0.01, "the mouse still turned him " + turned + " degrees while the device ran");
                leaps(c, MATE_SLOT, "his own device line", () -> line(c, done(me)));
                c.check(!(Boolean) c.onClient(mc -> Mod.staticCall("fastleap.I4LeapFeature", "blocksInput")), "inputs still held after the leap");
                double after = walked(c);
                c.check(after > 0.3, "W walked only " + after + " blocks after the leap");
                SimonSaysCases.arriveAt(c, X, Y, Z, 270f, 0f);
                c.note("W: held " + held + " blocks on the lit device, " + after + " after the leap; mouse turned " + turned);

                // Fast Leap with Prevent Inputs off: a click with shots still to do must not leap out.
                set(c, "setPreventInputs", false);
                set(c, "setAuto", false);
                set(c, "setFastLeap", true);
                c.ctx().runOnClient(mc -> Mod.staticCall("fastleap.I4LeapFeature", "onWorldChange"));
                c.waitUntil("the device running again", mc -> (Boolean) Mod.field("fastleap.I4LeapFeature", "deviceStarted"), 60);
                int before = chatCount(c, "Device still running - not leaping");
                stays(c, "a left click with the device still lit", () -> click(c));
                c.check(chatCount(c, "Device still running - not leaping") == before + 1, "no line saying why the click did not leap");
                line(c, done(me));
                leaps(c, MATE_SLOT, "a left click once the device is done", () -> click(c));
            }
        });
    }

    /** Blocks walked with W held 8 ticks. */
    private static double walked(Session c) {
        double x = c.onClient(mc -> mc.player.getX());
        c.ctx().getInput().holdKeyFor(o -> o.keyUp, 8);
        c.ctx().waitTicks(4);
        return Math.abs(c.onClient(mc -> mc.player.getX()) - x);
    }

    /** Degrees a mouse move turned him. */
    private static double turned(Session c) {
        c.ctx().getInput().moveCursor(1, 0); // MouseHandler drops the first move after a join
        c.ctx().waitTicks(2);
        float yaw = c.onClient(mc -> mc.player.getYRot());
        c.ctx().getInput().moveCursor(120, 0);
        c.ctx().waitTicks(3);
        return Math.abs(c.onClient(mc -> mc.player.getYRot()) - yaw);
    }

    // ---- his own action in the same tick -------------------------------------------------------------------------

    private static void sameTick(Session c, String act) throws Exception {
        pad(c, "AUTO", me -> {
            if (act.equals("attack")) {
                c.server().command(String.format(Locale.ROOT, "testkit spawn %s %.1f %.0f %.1f", FOE, X + 1.5, Y, Z));
                c.server().sync(20);
                c.onClient(mc -> {
                    mc.player.setXRot(22f);
                    return null;
                });
                c.ctx().waitTicks(4);
            }
            if (act.equals("click")) {
                c.hx().call("menu.show", menu());
                c.waitUntil("a menu", mc -> mc.player.containerMenu != mc.player.inventoryMenu, 60);
                c.ctx().waitTicks(5);
            }
            WireCapture.start();
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(CrystalLeap1112Cases.FF, "onChat", net.minecraft.network.chat.Component.literal(done(me)));
                switch (act) {
                    case "use-key" -> KeyMapping.click((InputConstants.Key) Mod.field(mc.options.keyUse, "key"));
                    case "attack" -> KeyMapping.click((InputConstants.Key) Mod.field(mc.options.keyAttack, "key"));
                    // His hotbar key, read after the mod's tick-start step as a real press is (setting the slot here was undone unsent).
                    case "swap" -> KeyMapping.click((InputConstants.Key) Mod.field(mc.options.keyHotbarSlots[1], "key"));
                    case "second" -> Mod.staticCall(CrystalLeap1112Cases.FF, "onChat",
                            net.minecraft.network.chat.Component.literal(done(me)));
                    default -> mc.gameMode.handleContainerInput(mc.player.containerMenu.containerId, 20, 0,
                            ContainerInput.PICKUP, mc.player);
                }
            });
            c.waitUntil("the leap finished (cooldown starts)", mc -> cooldown(c) > 0, 80);
            c.ctx().waitTicks(8);
            WireCapture.stop();
            c.note(act + " wire by client tick: " + ticks());
            int uses = count("UseItem"), clicks = count("ContainerClick");
            int leapTick = act.equals("click") ? firstTick("ContainerClick") : firstTick("UseItem");
            c.check(leapTick >= 0, "no leap packet went out: " + ticks());
            switch (act) {
                case "use-key" -> c.check(uses >= 1 && clicks == 1, "use-key: " + uses + " uses, " + clicks + " menu clicks");
                // His attack goes first; the leap's use waits one tick.
                case "attack" -> {
                    int hit = Math.max(firstTick("AttackPacket"), firstTick("InteractPacket"));
                    c.check(hit >= 0, "his attack never went out: " + ticks());
                    c.check(leapTick == hit + 1, "the leap must follow his attack by one tick (attack " + hit + ", leap "
                            + leapTick + "): " + ticks());
                }
                case "swap" -> c.check(firstTick("SetCarriedItem") >= 0, "his hotbar swap never went out: " + ticks());
                case "second" -> c.check(uses == 1 && clicks == 1, "two lines in one tick: " + uses + " uses, " + clicks + " clicks");
                default -> c.check(clicks >= 2, "his container click and the leap's: " + clicks + " clicks, want 2");
            }
            c.check(clicks >= 1, "the leap did not complete");
        });
    }
}
