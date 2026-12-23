package dev.testkit.gametest.boss;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McPackets;
import dev.testkit.gametest.ModScreenOpen;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.hx.TriggerTiming;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ambient.Bat;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Thorn Triggerbot (mod thorn-trigger-aim-1223; killer560, 2026-12-23: "it should just always hold if looking at him and
 * there are 0 blocks in the way. and remove the triggerbot keybind option"; the key is 527-ui-thorn-triggerbot-fold). The F4
 * Thorn fight on a stone platform, Thorn a NoAI ghast 14 blocks off. A throw is a use_item packet counted on the wire.
 * <ul>
 *   <li>835-boss-grim-thorn-triggerbot: a clear line holds, and so do a sapling and a bat on it; a stone block, a look away
 *       or a stick in hand let go; his own right click is never let go for him.</li>
 *   <li>1223-boss-thorn-oldconfig: a config saved with Only When Aimed At Thorn off needs the aim all the same.</li>
 *   <li>1223-boss-thorn-edge: the look moves between ticks, off Thorn one tick in five and then on him one tick in five:
 *       every throw's own look meets him, and none he was due is lost.</li>
 *   <li>1223-boss-thorn-wallgap: a look over a low wall, through the half block its collision has on top, holds.</li>
 *   <li>1223-boss-thorn-keys: no throw with the item of a hotbar key he just pressed, under the Emergency Cancel Key or in
 *       Freecam; switched off in the mod's menu it lets go there and then; the game's Use Item option on Toggle holds and
 *       lets go the same.</li>
 *   <li>1105-same-thorn-&lt;act&gt;, 1223-same-thorn-&lt;act&gt;: his own action in the throw's tick, GrimAC default and
 *       experimental.</li>
 * </ul>
 */
final class ThornAim1223Cases {

    private static final String CFG = "thorn.ThornConfig";
    private static final String BOT = "thorn.ThornTriggerbot";
    private static final String TRIBAL = "minecraft:iron_sword[custom_data={id:\"TRIBAL_SPEAR\"},"
            + "custom_name={text:\"Tribal Spear\",color:\"blue\",italic:false}]";
    private static final AABB ROOM = new AABB(30, 160, 50, 50, 190, 80);
    /** On the line from his eye to Thorn's middle, two blocks above the platform. */
    private static final BlockPos ON_LINE = new BlockPos(40, 171, 54);
    /** Behind his back, level: nothing on that line. */
    private static final Vec3 BEHIND = new Vec3(40.5, 171.6, 40.0);

    /** Runs behind the mod's own handlers at each tick's end: where his mouse and keys move between two ticks. */
    private static volatile Consumer<Minecraft> between;
    private static boolean hooked;

    private ThornAim1223Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1223-boss-thorn-oldconfig", ThornAim1223Cases::oldConfig);
        s.test("1223-boss-thorn-edge", ThornAim1223Cases::edge);
        s.test("1223-boss-thorn-wallgap", ThornAim1223Cases::wallGap);
        s.test("1223-boss-thorn-keys", ThornAim1223Cases::keys);
        s.test("1105-same-thorn-attack", c -> same(c, SameTick.Act.ATTACK));
        s.test("1105-same-thorn-swap", c -> same(c, SameTick.Act.SWAP));
        s.test("1223-same-thorn-click", c -> same(c, SameTick.Act.OPEN_CLICK));
        s.test("1223-same-thorn-tp", c -> same(c, SameTick.Act.TP));
        s.test("1223-same-thorn-use", ThornAim1223Cases::sameUse);
    }

    private interface Fight {
        /** {@code thorn}: his middle. */
        void run(Vec3 thorn) throws Exception;
    }

    /** The Thorn fight with the triggerbot off, two Tribal Spears in slots 4 and 5 (4 held) and a stick in slot 0. */
    private static void fight(Session c, Fight body) throws Exception {
        Path file = (Path) Mod.field(CFG, "CONFIG_PATH");
        byte[] saved = Files.exists(file) ? Files.readAllBytes(file) : null;
        if (!hooked) {
            hooked = true;
            ClientTickEvents.END_CLIENT_TICK.register(mc -> {
                Consumer<Minecraft> b = between;
                if (b != null && mc.player != null) b.accept(mc);
            });
        }
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings ip = GrimTickCases.hypixelIp(c)) {
            bot(c, false);
            c.server().command("item replace entity @a hotbar.0 with stick");
            c.server().command("item replace entity @a hotbar.4 with " + TRIBAL);
            c.server().command("item replace entity @a hotbar.5 with " + TRIBAL);
            c.server().command("forceload add 34 42 46 76");
            c.server().sync(20);
            c.server().command("fill 34 167 42 46 169 56 stone");
            // Not onPlatform: its first landing can beat the chunk (GroundSpoof in the setup).
            SimonSaysCases.arriveAt(c, 40.5, 170.0, 47.7, 0f, 0f);
            slot(c, 4);
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F4)");
            c.waitUntil("DungeonState F4", mc -> "F4".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            c.hx().chat("[BOSS] Thorn: Welcome Adventurers! I am Thorn, the Spirit! And host of the Vegan Trials!");
            c.waitUntil("in the Thorn fight", mc -> Boolean.TRUE.equals(Mod.staticCall("thorn.ThornFeature", "inThornBoss")), 100);
            c.server().command("kill @e[tag=pngthorn]");
            summon(c, "ghast 40.5 169 62", "CustomName:\"Thorn\"", Ghast.class);
            WireCapture.describe = ThornAim1223Cases::describe;
            body.run(thornBox(c).getCenter());
        } finally {
            between = null;
            WireCapture.stop();
            WireCapture.describe = null;
            if (saved == null) {
                Files.deleteIfExists(file);
            } else {
                Files.write(file, saved);
            }
            c.onClient(mc -> {
                Mod.staticCall(CFG, "load");
                Mod.set(CFG, "setTriggerbot", false);
                mc.options.toggleUse().set(false);
                mc.options.keyUse.setDown(false);
                return null;
            });
            c.server().command("kill @e[tag=pngthorn]");
            c.server().command("kill @e[tag=sametick]");
            // Home before the floor under him goes: clearing first dropped him a tick (GroundSpoof + Simulation).
            GrimTickCases.home(c);
            c.server().sync(5);
            c.server().command("fill 34 167 42 46 172 56 air");
            c.server().command("forceload remove 34 42 46 76");
            c.server().command("clear @a");
        }
    }

    private static void summon(Session c, String mobAt, String nbt, Class<? extends Entity> type) {
        c.server().command("summon " + mobAt + " {Tags:[\"pngthorn\"],NoAI:1b,NoGravity:1b,Silent:1b,PersistenceRequired:1b"
                + (nbt.isEmpty() ? "" : "," + nbt) + "}");
        c.waitUntil("the client to have the " + mobAt, mc -> mc.level.getEntitiesOfClass(type, ROOM, Entity::isAlive).size() == 1, 200);
    }

    private static AABB thornBox(Session c) {
        return c.onClient(mc -> mc.level.getEntitiesOfClass(Ghast.class, ROOM, Entity::isAlive).get(0).getBoundingBox());
    }

    // ---- what goes out ----------------------------------------------------------------------------------------------

    private static String describe(Object p) {
        if (p instanceof ServerboundUseItemPacket u) return "use " + McPackets.useItemYRot(u) + " " + McPackets.useItemXRot(u);
        if (p instanceof ServerboundSetCarriedItemPacket h) return "slot " + h.getSlot();
        return p instanceof ServerboundClientTickEndPacket ? "end" : "";
    }

    /** What went out in the next {@code ticks} client ticks, as {@link #describe} words. */
    private static List<String> wire(Session c, int ticks) {
        WireCapture.start();
        c.ctx().waitTicks(ticks);
        WireCapture.stop();
        return WireCapture.snapshot().stream().map(WireCapture.Sent::text).filter(t -> !t.isEmpty()).toList();
    }

    /** Throws in the next {@code ticks} client ticks. */
    private static int throwsIn(Session c, int ticks) {
        return (int) wire(c, ticks).stream().filter(t -> t.startsWith("use ")).count();
    }

    private static void holds(Session c, String what) {
        int n = throwsIn(c, 20);
        boolean down = keyDown(c);
        c.note(what + ": " + n + " throws in 20 ticks, key " + (down ? "held" : "up"));
        c.check(down && n >= 4, what + ": it does not hold (" + n + " throws in 20 ticks, key " + (down ? "held" : "up") + ")");
    }

    /** The key is up one tick after what just changed, and nothing goes out from then on. */
    private static void letsGo(Session c, String what) {
        c.ctx().waitTicks(1);
        boolean down = keyDown(c);
        int n = throwsIn(c, 20);
        c.note(what + ": key " + (down ? "still held" : "up") + " after one tick, " + n + " throws in the next 20");
        c.check(!down && n == 0, what + ": it does not let go (key " + (down ? "held" : "up") + " after one tick, " + n + " throws)");
    }

    /** Switched off in the mod's own menu in the middle of a hold: the key is up under the menu and once it is closed. */
    private static void offInMenu(Session c, String what) {
        c.onClient(mc -> ModScreenOpen.open(mc, ModScreenOpen.Which.MENU));
        c.ctx().waitTicks(3);
        c.check(keyDown(c), what + ": the mod's menu alone ended the hold");
        bot(c, false);
        letsGo(c, what + ", switched off in the menu");
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            return null;
        });
        letsGo(c, what + ", the menu closed");
        bot(c, true);
    }

    private static boolean keyDown(Session c) {
        return c.onClient(mc -> mc.options.keyUse.isDown());
    }

    // ---- what he does -----------------------------------------------------------------------------------------------

    private static void bot(Session c, boolean on) {
        c.onClient(mc -> {
            Mod.set(CFG, "setTriggerbot", on);
            return null;
        });
    }

    private static void slot(Session c, int slot) {
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(slot);
            return null;
        });
    }

    private static void setBlock(Session c, BlockPos at, String block, Predicate<net.minecraft.world.level.block.state.BlockState> there) {
        c.server().command("setblock " + at.getX() + " " + at.getY() + " " + at.getZ() + " " + block);
        c.waitUntil("the client to have " + block, mc -> there.test(mc.level.getBlockState(at)), 100);
    }

    /** What the crosshair line meets on the way to {@code to}, by drawn shapes or by collision. */
    private static BlockPos blockOnLine(Session c, Vec3 to, ClipContext.Block shape) {
        return c.onClient(mc -> {
            BlockHitResult hit = mc.level.clip(new ClipContext(mc.player.getEyePosition(), to, shape, ClipContext.Fluid.NONE, mc.player));
            return hit.getType() == HitResult.Type.MISS ? null : hit.getBlockPos();
        });
    }

    // ---- cases ------------------------------------------------------------------------------------------------------

    /** 835. */
    static void line(Session c) throws Exception {
        fight(c, thorn -> {
            TriggerTiming.look(c, thorn);
            bot(c, true);
            long since = c.hx().head();
            holds(c, "a clear line to Thorn");
            int heard = c.hx().events(since, "use_item").size();
            c.check(heard >= 4, "the server heard only " + heard + " throws");

            setBlock(c, ON_LINE, "stone", b -> !b.isAir());
            letsGo(c, "a stone block on the line");
            c.check(ON_LINE.equals(blockOnLine(c, thorn, ClipContext.Block.OUTLINE)), "the stone is not on the crosshair line");
            setBlock(c, ON_LINE.below(), "dirt", b -> !b.isAir());
            setBlock(c, ON_LINE, "oak_sapling", b -> !b.isAir() && b.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, ON_LINE).isEmpty());
            c.check(ON_LINE.equals(blockOnLine(c, thorn, ClipContext.Block.OUTLINE)), "the sapling is not on the crosshair line");
            holds(c, "a sapling on the line");
            setBlock(c, ON_LINE, "air", b -> b.isAir());

            summon(c, "bat 40.5 171.2 54", "", Bat.class);
            c.check(c.onClient(mc -> mc.level.getEntitiesOfClass(Bat.class, ROOM, Entity::isAlive).get(0).getBoundingBox()
                    .clip(mc.player.getEyePosition(), thorn).isPresent()), "the bat is not on the crosshair line");
            holds(c, "a bat on the line");

            TriggerTiming.look(c, BEHIND);
            letsGo(c, "a look away");
            slot(c, 0);
            TriggerTiming.look(c, thorn);
            letsGo(c, "a stick in his hand, on Thorn");
            TriggerTiming.look(c, BEHIND);
            slot(c, 4);

            // His own right click, down before the look comes to Thorn: he throws, and it stays down when the look leaves.
            c.ctx().getInput().holdKey(o -> o.keyUse);
            try {
                c.ctx().waitTicks(2);
                TriggerTiming.look(c, thorn);
                holds(c, "his own right click on Thorn");
                c.check(!c.onClient(mc -> (Boolean) Mod.staticCall(BOT, "isHolding")), "the triggerbot took over his own right click");
                TriggerTiming.look(c, BEHIND);
                holds(c, "his own right click, looking away");
            } finally {
                c.ctx().getInput().releaseKey(o -> o.keyUse);
            }
        });
    }

    private static void oldConfig(Session c) throws Exception {
        fight(c, thorn -> {
            Path file = (Path) Mod.field(CFG, "CONFIG_PATH");
            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"triggerbot\": true, \"triggerbotAimed\": false}");
            c.onClient(mc -> {
                Mod.staticCall(CFG, "load");
                return null;
            });
            TriggerTiming.look(c, thorn);
            holds(c, "an old config with the aim off, on Thorn");
            TriggerTiming.look(c, BEHIND);
            letsGo(c, "an old config with the aim off, looking away");
            c.onClient(mc -> Mod.call(Mod.cfg(CFG), "save"));
            String text = Files.readString(file);
            c.check(text.contains("\"triggerbot\": true") && !text.contains("triggerbotAimed"), "the next save kept the old switch: " + text);
        });
    }

    private static void edge(Session c) throws Exception {
        fight(c, thorn -> {
            AABB box = thornBox(c);
            Vec3 eye = c.onClient(mc -> mc.player.getEyePosition());
            bot(c, true);
            for (int on : new int[]{4, 1}) {
                TriggerTiming.look(c, BEHIND);
                c.ctx().waitTicks(6);
                int[] n = {0};
                between = mc -> TriggerTiming.aim(mc, n[0]++ % 5 < on ? thorn : BEHIND);
                int aimed = 0;
                int stray = 0;
                for (String t : wire(c, 100)) {
                    if (!t.startsWith("use ")) continue;
                    String[] look = t.split(" ");
                    Vec3 dir = Vec3.directionFromRotation(Float.parseFloat(look[2]), Float.parseFloat(look[1]));
                    if (box.clip(eye, eye.add(dir.scale(64))).isPresent()) aimed++;
                    else stray++;
                }
                between = null;
                String what = "on Thorn " + on + " tick(s) in 5, 100 ticks";
                c.note(what + ": " + aimed + " throws at him, " + stray + " past him");
                // One throw in five ticks either way: the use key repeats every four, and the fifth is due off him.
                c.check(stray == 0, what + ": " + stray + " throws went out with the look off him");
                c.check(aimed >= 17, what + ": only " + aimed + " of 20 throws");
            }
        });
    }

    private static void wallGap(Session c) throws Exception {
        fight(c, thorn -> {
            c.server().command("fill 39 170 54 41 170 54 cobblestone_wall");
            BlockPos wall = ON_LINE.below();
            Vec3 over = new Vec3(40.5, 170.37, 60.0);
            c.waitUntil("the client to have the wall", mc -> !mc.level.getBlockState(wall.east()).isAir(), 100);
            c.ctx().waitTicks(2);
            c.check(blockOnLine(c, over, ClipContext.Block.OUTLINE) == null
                    && wall.equals(blockOnLine(c, over, ClipContext.Block.COLLIDER)), "the look does not pass through the gap over the wall");
            TriggerTiming.look(c, over);
            bot(c, true);
            holds(c, "a look over a low wall");
        });
    }

    private static void keys(Session c) throws Exception {
        fight(c, thorn -> {
            TriggerTiming.look(c, thorn);
            bot(c, true);
            // Hotbar key 1 (a stick) between two ticks, at each phase of the throws: vanilla reads it before the use key.
            int strays = 0;
            for (int i = 0; i < 8; i++) {
                slot(c, 4);
                int n = throwsIn(c, 9 + i);
                c.check(n >= 2, "it does not hold with the spear back in hand (" + n + " throws)");
                c.onClient(mc -> {
                    KeyMapping.click(mc.options.keyHotbarSlots[0].getDefaultKey());
                    return null;
                });
                List<String> sent = wire(c, 3);
                int swap = sent.indexOf("slot 0");
                c.check(swap >= 0, "his hotbar key never went out: " + sent);
                strays += (int) sent.subList(swap, sent.size()).stream().filter(t -> t.startsWith("use ")).count();
            }
            c.note("hotbar key to a stick, 8 times: " + strays + " uses of the stick");
            c.check(strays == 0, strays + " of 8 hotbar key presses used the stick");
            slot(c, 4);

            c.onClient(mc -> {
                mc.options.toggleUse().set(true);
                return null;
            });
            holds(c, "Use Item on Toggle");
            TriggerTiming.look(c, BEHIND);
            letsGo(c, "Use Item on Toggle, looking away");
            TriggerTiming.look(c, thorn);
            holds(c, "Use Item on Toggle, back on Thorn");
            offInMenu(c, "Use Item on Toggle");
            c.onClient(mc -> {
                mc.options.toggleUse().set(false);
                return null;
            });
            holds(c, "Use Item on Hold");
            offInMenu(c, "Use Item on Hold");
            holds(c, "switched on again");

            c.onClient(mc -> {
                Mod.setField("macrostop.MacroStop", "emergencyHold", true);
                return null;
            });
            try {
                letsGo(c, "the Emergency Cancel Key");
            } finally {
                c.onClient(mc -> Mod.staticCall("macrostop.MacroStop", "release", "testkit"));
            }
            holds(c, "after the Emergency Cancel Key");

            try (HxKit.Settings freecam = new HxKit.Settings(c).with("freecam.FreecamConfig", "Enabled", true)) {
                c.waitUntil("Freecam", mc -> Boolean.TRUE.equals(Mod.staticCall("freecam.FreecamFeature", "isActive")), 40);
                letsGo(c, "Freecam");
            }
            holds(c, "after Freecam");
        });
    }

    // ---- same tick --------------------------------------------------------------------------------------------------

    /**
     * Vanilla sends each throw (the triggerbot only holds the key), in its own order with his action; GrimAC is the judge.
     * A throw is due every fourth tick, so an attack or a teleport every second tick can miss all of them: every third meets some.
     */
    private static void same(Session c, SameTick.Act act) throws Exception {
        fight(c, thorn -> {
            TriggerTiming.look(c, thorn);
            c.ctx().waitTicks(3);
            if (act == SameTick.Act.ATTACK) {
                SameTickGapCases.zombie(c, 40.5, 170, 49.0);
            }
            long since = c.hx().head();
            SameTick st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.ATTACK ? 3 : 1,
                    p -> p instanceof ServerboundUseItemPacket, 4, 5));
            try {
                bot(c, true);
                for (int t = 0; t < 60; t++) {
                    if (act == SameTick.Act.TP && t % 3 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    c.ctx().waitTicks(1);
                }
                boolean holding = c.onClient(mc -> (Boolean) Mod.staticCall(BOT, "isHolding"));
                bot(c, false);
                c.ctx().waitTicks(5);
                int heard = c.hx().events(since, "use_item").size();
                c.note("holding " + holding + ", the server heard " + heard + " throws in 60 ticks");
                c.check(holding && heard >= 5, "the triggerbot did not hold on Thorn: " + holding + ", " + heard + " throws in 60 ticks");
                SameTick.judge(c, st, "thorn triggerbot, his " + act, SameTick.Expect.SHARE);
            } finally {
                c.onClient(mc -> {
                    st.close();
                    return null;
                });
            }
        });
    }

    /** His own right click on the key it holds, every 8th tick, so each second throw falls due in his click's tick: one use. */
    private static void sameUse(Session c) throws Exception {
        fight(c, thorn -> {
            TriggerTiming.look(c, thorn);
            c.ctx().waitTicks(3);
            bot(c, true);
            int[] n = {0};
            int[] clicks = {0};
            between = mc -> {
                if (n[0]++ % 8 == 7) {
                    KeyMapping.click(mc.options.keyUse.getDefaultKey());
                    clicks[0]++;
                }
            };
            List<String> sent = wire(c, 80);
            between = null;
            int uses = 0;
            int inTick = 0;
            int most = 0;
            for (String t : sent) {
                if (t.startsWith("use ")) {
                    uses++;
                    most = Math.max(most, ++inTick);
                } else if (t.equals("end")) {
                    inTick = 0;
                }
            }
            c.note("his " + clicks[0] + " right clicks over the held key: " + uses + " throws in 80 ticks, at most " + most + " in one tick");
            c.check(clicks[0] >= 9 && uses > clicks[0] + 5, "his clicks or its throws never went out (" + clicks[0] + ", " + uses + ")");
            c.check(most == 1, most + " uses in one tick");
        });
    }
}
