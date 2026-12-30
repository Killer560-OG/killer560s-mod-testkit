package dev.testkit.gametest.hx;

import java.util.List;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for Hide When Low's wait (ac-hide-low-1129, cheat jar only): {@code HideWhenLow.testHealHere(true)}
 * starts the wait in place as a Healer, so for {@link #TICKS} ticks it holds the sneak, swaps to the wither blade in slot 2,
 * turns the body straight down and casts Wither Impact once a second, and sends Healing Circle (Drop Stack) every 2 s. His
 * own right click, a hit on an interaction entity round him, a hotbar scroll between slots 4 and 5, an inventory click or
 * the server's teleport accept land in the same ticks. Pass: GrimAC (default and experimental checkouts) silent, both on
 * the wire in shared ticks ({@code SameTick.Expect.MET}), at least 3 casts and 1 Healing Circle sent.
 * Names: 1129-hx-hidelow-same-idle, 1129-hx-hidelow-same-use, 1129-hx-hidelow-same-attack, 1129-hx-hidelow-same-swap,
 * 1129-hx-hidelow-same-click, 1129-hx-hidelow-same-tp. {@code 1223-hx-hidelow-keep-slot}: the slot he picks during the wait
 * is the one its end leaves him on, not the one he had before it.
 * <p>
 * <b>1222-hx-hidelow-defend-*</b> (mod hidelow-defend-1129): the same six with a no-AI husk 1.5 blocks behind him, a mob
 * that followed him in. The wait must also melee it ({@code DefendMelee.hits()} kind 2, attack packets on the wire), with
 * GrimAC silent on both configs, and the idle row proves the hits cost no cast its tick: with a mob in the blast a Wither
 * Impact goes every 15 ticks, and no gap between two casts may be longer. The origin jar of 12-22 sends no hit.
 */
final class HxHideLow1129Cases {

    private static final String HIDE = "autosecret.HideWhenLow";
    private static final String DEFEND = "autoclear.DefendMelee";
    private static final String BLADE = "minecraft:iron_sword[custom_data={id:\"HYPERION\"}]";
    private static final int TICKS = 240;
    /** With a mob within the blast the wait casts on every 15th tick (10 ticks apart at least, on a tick count of 5). */
    private static final int MOB_CAST_GAP = 15;

    private static boolean hooked;
    private static volatile boolean sampling;
    private static int sampleTick;
    private static int sampleCasts;
    /** The END tick (counted from the wait's start) of every Wither Impact of the running defend case. */
    private static final java.util.List<Integer> CAST_AT = new java.util.ArrayList<>();

    private HxHideLow1129Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "attack", "swap", "click", "tp"}) {
            s.test("1129-hx-hidelow-same-" + a, c -> same(c, a, false));
            s.test("1222-hx-hidelow-defend-" + a, c -> same(c, a, true));
        }
        s.test("1224-hx-hidelow-togglesneak", HxHideLow1129Cases::toggleSneak);
        s.test("1223-hx-hidelow-keep-slot", HxHideLow1129Cases::keepSlot);
    }

    private static int held(net.minecraft.client.Minecraft mc) {
        return mc.player.getInventory().getSelectedSlot();
    }

    private static void keepSlot(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Hide When Low is cheat-only (Dungeons Autopilot)");
            return;
        }
        try {
            stage(c, false);
            c.onClient(mc -> Mod.staticCall(HIDE, "testHealHere", Boolean.FALSE)); // no Healer: Healing Circle would drop what he holds
            c.waitUntil("the blade in his hand", mc -> held(mc) == 2, 100);
            c.onClient(mc -> {
                net.minecraft.client.KeyMapping.click(mc.options.keyHotbarSlots[5].getDefaultKey());
                return null;
            });
            c.waitUntil("his slot 6 in hand", mc -> held(mc) == 5, 20);
            int casts = count(c, "casts");
            c.waitUntil("the next Wither Impact", mc -> (Integer) Mod.staticCall(HIDE, "casts") > casts && held(mc) == 2, 100);
            c.onClient(mc -> {
                Mod.setField(HIDE, "state", Mod.enumValue(HIDE + "$State", "RESTORE")); // its end on health, which a test wait never reaches
                return null;
            });
            c.waitUntil("the wait over", mc -> "IDLE".equals(String.valueOf(Mod.staticCall(HIDE, "state"))), 100);
            c.ctx().waitTicks(5);
            int slot = c.onClient(HxHideLow1129Cases::held);
            c.check(slot == 5, "the wait ended on slot " + (slot + 1) + ", want the 6 he picked during it");
        } finally {
            c.onClient(mc -> {
                Mod.setField(HIDE, "test", false);
                return null;
            });
            clean(c);
        }
    }

    /** Hide-wait melee hits (kind 2) on entity {@code id} among the mod's newest 64 hits; every row has its own husk. */
    @SuppressWarnings("unchecked")
    private static int hideHits(Session c, int id) {
        return c.onClient(mc -> (int) ((java.util.List<long[]>) Mod.staticCall(DEFEND, "hits")).stream()
                .filter(h -> h[2] == 2 && h[1] == id).count());
    }

    private static int huskId(Session c) {
        return c.onClient(mc -> husk(mc).getId());
    }

    private static void onEndTick(net.minecraft.client.Minecraft mc) {
        if (!sampling) {
            return;
        }
        sampleTick++;
        int n = (Integer) Mod.staticCall(HIDE, "casts");
        if (n != sampleCasts) {
            sampleCasts = n;
            CAST_AT.add(sampleTick);
        }
    }

    private static void stage(Session c, boolean target, boolean mob) {
        stage(c, target);
        if (!mob) {
            return;
        }
        BlockPos door = (BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", 1);
        // Behind him (he faces -x), 1.5 blocks from his eye to its box: every hit turns the body right round.
        c.server().command(String.format(java.util.Locale.ROOT, "summon minecraft:husk %.2f 69 %.2f {NoAI:1b,Silent:1b,Invulnerable:1b,"
                + "PersistenceRequired:1b,Health:1000f,attributes:[{id:\"minecraft:max_health\",base:1000}],"
                + "Tags:[\"sametick\"]}", door.getX() + 2.3, door.getZ() + 0.5));
        c.waitUntil("the husk beside him on the client", mc -> husk(mc) != null, 200);
        c.ctx().waitTicks(10);
    }

    private static net.minecraft.world.entity.LivingEntity husk(net.minecraft.client.Minecraft mc) {
        for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
            if (e.getType().getDescriptionId().equals("entity.minecraft.husk") && e.isAlive() && e.distanceToSqr(mc.player) < 16
                    && e instanceof net.minecraft.world.entity.LivingEntity h) {
                return h;
            }
        }
        return null;
    }

    private static void stage(Session c, boolean target) {
        dungeon(c);
        BlockPos door = (BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", 1);
        int x = door.getX();
        int z = door.getZ();
        c.server().command("forceload add " + (x - 8) + " " + (z - 8) + " " + (x + 8) + " " + (z + 8));
        c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x - 6, z - 6, x + 6, z + 6));
        c.server().command(String.format("fill %d 69 %d %d 75 %d air", x - 6, z - 6, x + 6, z + 6));
        c.ctx().waitTicks(5);
        c.hx().call("dungeon.tp", "x", x + 0.5, "y", 69.0, "z", z + 0.5, "yaw", 90f, "pitch", 0f);
        noBlade(c);
        c.hx().give(2, BLADE);
        c.hx().give(4, "minecraft:stick");
        c.hx().give(5, "minecraft:stick");
        c.hx().call("dungeon.abilities", "enabled", true);
        c.server().command("kill @e[tag=sametick]");
        if (target) {
            c.server().command(String.format(java.util.Locale.ROOT, "summon minecraft:interaction %.2f 66 %.2f "
                    + "{width:12f,height:8f,response:true,Tags:[\"sametick\"]}", x + 0.5, z + 0.5));
        }
        c.waitUntil("one blade, in slot 3", mc -> (Integer) Mod.staticCall("autoroutes.ItemIdentity", "findHotbarSlot", mc.player, "HYPERION") == 2, 100);
        c.waitUntil("the floor on the client", mc -> !mc.level.getBlockState(new BlockPos(x, 68, z)).isAir(), 200);
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(4);
            return null;
        });
        c.waitUntil("standing on the floor", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 69) < 0.01
                && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-6, 200);
        c.ctx().waitTicks(20);
    }

    /**
     * Healing Circle is Drop Stack, and this server really drops the blade: he picks it up into slot 1, and as the mod rightly predicts
     * no drop, a ghost of it stays in the client's slot. The next case would use one of those instead of its own.
     */
    private static void noBlade(Session c) {
        c.server().command("kill @e[type=minecraft:item]");
        c.server().command("clear @a minecraft:iron_sword[custom_data~{id:\"HYPERION\"}]");
        c.ctx().waitTicks(10); // console commands run after a give sent behind them, and would take that blade
        c.onClient(mc -> {
            var inv = mc.player.getInventory();
            for (int i = 0; i < 9; i++) {
                if (inv.getItem(i).is(net.minecraft.world.item.Items.IRON_SWORD)) {
                    inv.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
                }
            }
            return null;
        });
    }

    private static void clean(Session c) {
        c.onClient(mc -> {
            Mod.staticCall(HIDE, "testHealHere", (Object) null);
            mc.options.keyShift.setDown(false);
            if (sampling) {   // a defend row that threw
                sampling = false;
                dev.testkit.harness.WireCapture.stop();
            }
            return null;
        });
        c.hx().call("dungeon.abilities", "enabled", false);
        c.server().command("kill @e[tag=sametick]");
        c.server().command("forceload remove all");
        noBlade(c);
        for (int s : new int[]{2, 4, 5}) {
            c.hx().give(s, "minecraft:air");
        }
        hub(c);
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket
                || p instanceof ServerboundSetCarriedItemPacket h && h.getSlot() == 2
                || p instanceof ServerboundPlayerInputPacket in && in.input().shift()
                || p instanceof ServerboundPlayerActionPacket a && a.getAction() == ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS;
    }

    private static int count(Session c, String what) {
        return c.onClient(mc -> (Integer) Mod.staticCall(HIDE, what));
    }

    /** With Sneak on Toggle the Healer's sneak stays down through the wait and comes up when it ends. */
    private static void toggleSneak(Session c) {
        if (!Mod.isCheat()) {
            c.note("legit jar: Hide When Low is cheat-only (Dungeons Autopilot)");
            return;
        }
        boolean was = c.onClient(mc -> mc.options.toggleCrouch().get());
        int flags0 = c.scenario().flags().size();
        try {
            stage(c, false);
            c.onClient(mc -> {
                mc.options.toggleCrouch().set(true);
                Mod.staticCall(HIDE, "testHealHere", Boolean.TRUE);
                return null;
            });
            c.ctx().waitTicks(5);
            int down = 0;
            for (int i = 0; i < 40; i++) {
                c.ctx().waitTick();
                down += c.onClient(mc -> mc.options.keyShift.isDown()) ? 1 : 0;
            }
            c.onClient(mc -> {
                Mod.staticCall(HIDE, "testHealHere", (Object) null);
                return null;
            });
            c.ctx().waitTicks(5);
            boolean after = c.onClient(mc -> mc.options.keyShift.isDown());
            c.note("sneak down on " + down + " of 40 ticks of the wait, " + (after ? "DOWN" : "up") + " after it");
            c.check(down >= 38, "the Healer's sneak was down on only " + down + " of 40 ticks");
            c.check(!after, "sneak is still down after the wait ended");
            List<String> flags = c.scenario().flags();
            c.check(flags.size() == flags0, "GrimAC flagged: " + List.copyOf(flags.subList(flags0, flags.size())));
        } finally {
            c.onClient(mc -> {
                mc.options.toggleCrouch().set(was);
                return null;
            });
            clean(c);
        }
    }

    private static void same(Session c, String a, boolean defend) {
        if (!Mod.isCheat()) {
            c.note("legit jar: Hide When Low is cheat-only (Dungeons Autopilot)");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "click" -> SameTick.Act.SCREEN_CLICK;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        SameTick st = null;
        try {
            stage(c, act == SameTick.Act.ATTACK, defend);
            if (act == SameTick.Act.USE_CLICK) {
                // After our first cast the blade stays in hand, so his click is a Wither Impact too. With nothing to stop
                // it each one moves him 10 blocks and our cast waits out a teleport settle that never ends. Walls 5 out
                // keep him on the floor and past his click's reach.
                BlockPos at = c.onClient(mc -> mc.player.blockPosition());
                for (int[] w : new int[][]{{-5, -5, -5, 5}, {5, -5, 5, 5}, {-5, -5, 5, -5}, {-5, 5, 5, 5}}) {
                    c.server().command(String.format("fill %d 69 %d %d 72 %d stone", at.getX() + w[0], at.getZ() + w[1],
                            at.getX() + w[2], at.getZ() + w[3]));
                }
                c.ctx().waitTicks(5);
            }
            int casts0 = count(c, "casts");
            int circles0 = count(c, "circles");
            int huskId = defend ? huskId(c) : 0;
            if (defend) {
                c.onClient(mc -> {
                    if (!hooked) {
                        hooked = true;
                        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK
                                .register(HxHideLow1129Cases::onEndTick);
                    }
                    CAST_AT.clear();
                    sampleTick = 0;
                    sampleCasts = casts0;
                    dev.testkit.harness.WireCapture.start();
                    return null;
                });
            }
            if (act != null) {
                // His click every 3rd tick for a use or an attack: the wait gives his click its tick (the body goes back to
                // his look, our use waits), and its turn-then-use needs two ticks free of his click, which a click every
                // 2nd tick never leaves; the other acts stay every 2nd tick.
                int every = act == SameTick.Act.USE_CLICK || act == SameTick.Act.ATTACK ? 3 : 2;
                st = c.onClient(mc -> SameTick.start(act, every, HxHideLow1129Cases::feature, 4, 5));
            }
            c.onClient(mc -> {
                Mod.staticCall(HIDE, "testHealHere", Boolean.TRUE);
                sampling = defend;
                return null;
            });
            for (int i = 0; i < TICKS; i++) {
                if (act == SameTick.Act.SCREEN_CLICK && i % 30 == 1) {
                    c.onClient(mc -> {
                        dev.testkit.compat.McCompat.setScreen(mc,
                                new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                        return null;
                    });
                } else if (act == SameTick.Act.SCREEN_CLICK && i % 30 == 7) {
                    c.onClient(mc -> {
                        dev.testkit.compat.McCompat.setScreen(mc, null);
                        return null;
                    });
                }
                if (act == SameTick.Act.TP && i % 4 == 1) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                if (defend && act == SameTick.Act.USE_CLICK) {
                    // His own click is a Wither Impact and carries him off: the mob follows him.
                    c.server().command("execute at @a run tp @e[tag=sametick,type=husk] ~1.8 69 ~");
                }
                c.ctx().waitTick();
            }
            int casts = count(c, "casts") - casts0;
            int circles = count(c, "circles") - circles0;
            String state = c.onClient(mc -> String.valueOf(Mod.staticCall(HIDE, "state")));
            c.note("hide wait " + a + ": " + casts + " Wither Impact(s), " + circles + " Healing Circle(s), state " + state);
            c.check(casts >= 3, "only " + casts + " Wither Impact(s) in " + TICKS + " ticks (nothing tested)");
            c.check(circles >= 1, "no Healing Circle in " + TICKS + " ticks as Healer");
            if (defend) {
                String facts = c.onClient(mc -> {
                    sampling = false;
                    dev.testkit.harness.WireCapture.stop();
                    // 26.3: ServerboundAttackPacket; 26.2: the interact packet (his own attack row sends them too)
                    long wire = dev.testkit.harness.WireCapture.snapshot().stream().filter(x -> "play".equalsIgnoreCase(x.phase())
                            && (x.className().contains("AttackPacket") || x.className().contains("InteractPacket"))).count();
                    int gap = 0;
                    for (int i = 1; i < CAST_AT.size(); i++) {
                        gap = Math.max(gap, CAST_AT.get(i) - CAST_AT.get(i - 1));
                    }
                    net.minecraft.world.entity.LivingEntity h = husk(mc);
                    return wire + ";" + gap + ";" + (h == null ? -1 : (int) h.getHealth()) + ";" + CAST_AT;
                });
                String[] f = facts.split(";");
                int hits = hideHits(c, huskId);
                c.note("hide wait defend " + a + ": " + hits + " melee hit(s) on the husk, " + f[0] + " attack packet(s) on the"
                        + " wire, husk health " + f[2] + " of 1000, longest gap between two casts " + f[1] + " tick(s), casts at "
                        + f[3]);
                c.check(Integer.parseInt(f[2]) > 0, "setup: the husk beside him is gone, so no mob stood in reach to the end");
                c.check(hits >= (act == null ? 8 : 1), "only " + hits + " melee hit(s) on the mob beside him in " + TICKS
                        + " ticks of the hide wait");
                c.check(Long.parseLong(f[0]) >= hits, hits + " hit(s) counted, " + f[0] + " attack packet(s) on the wire");
                if (act == null) {
                    c.check(casts >= TICKS / MOB_CAST_GAP - 1 && Integer.parseInt(f[1]) <= MOB_CAST_GAP, casts
                            + " Wither Impact(s), longest gap " + f[1] + " ticks: a melee hit cost a cast its tick (a mob in the"
                            + " blast brings one every " + MOB_CAST_GAP + " ticks)");
                }
            }
            if (st != null) {
                // A click of his needs his screen open, and the wait sends nothing under it nor for the ticks it settles after
                // (ActionGate.SCREEN_SETTLE_TICKS): the two can never share a server tick, so that they stay apart is checked.
                SameTick.judge(c, st, "Hide When Low wait", "click".equals(a) ? SameTick.Expect.APART : SameTick.Expect.MET);
                st = null;
            }
        } finally {
            if (st != null) {
                SameTick st2 = st;
                c.onClient(mc -> {
                    st2.close();
                    return null;
                });
            }
            clean(c);
        }
    }
}
